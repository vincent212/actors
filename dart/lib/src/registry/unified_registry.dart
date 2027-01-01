import 'dart:async';
import 'dart:isolate';

import '../core/actor_ref.dart';
import '../core/message.dart';
import '../local/manager.dart';
import '../isolate/isolate_actor_ref.dart';
import 'registry_messages.dart';

/// Callback type for creating Swift actor references.
///
/// Used by [UnifiedRegistry] to decouple from PlatformBridge/Flutter.
/// The callback receives the actor name and sender name, and returns an ActorRef.
typedef SwiftActorRefFactory = ActorRef Function(String actorName, String senderName);

/// Unified registry for actor discovery across all execution contexts.
///
/// Tracks actors running in:
/// - **Manager** (same isolate) - direct reference via Manager
/// - **Worker isolates** - SendPort for cross-isolate communication
/// - **Swift** (iOS native) - Platform Channel via PlatformBridge
///
/// ## Architecture
///
/// The registry runs in the **main isolate** because:
/// 1. Platform Channels can only be called from main isolate
/// 2. It's the natural coordination point for all actors
///
/// Worker isolates communicate with the registry via SendPort.
/// Swift actors communicate via Platform Channel.
///
/// ## Usage
///
/// ```dart
/// // Create registry
/// final registry = UnifiedRegistry();
/// registry.start();
///
/// // Set up manager for same-isolate actors
/// final manager = Manager();
/// registry.setManager(manager);
///
/// // Set up platform bridge for Swift actors (iOS)
/// final bridge = PlatformBridge(transport, registry);
/// // PlatformBridge automatically registers with registry
///
/// // Spawn actors
/// manager.spawn(MyActor('localActor'));
///
/// // Spawn isolate actor (pass registry)
/// await IsolateActor.spawn(
///   name: 'workerActor',
///   factory: () => MyWorkerActor(),
///   registry: registry,
/// );
///
/// // Lookup any actor
/// final ref = registry.lookup('someActor', senderName: 'requester');
/// ref?.send(MyMessage(), null);
/// ```
class UnifiedRegistry {
  // ─────────────────────────────────────────────────────────────
  // ACTOR STORAGE
  // ─────────────────────────────────────────────────────────────

  /// Manager for same-isolate actors.
  Manager? _manager;

  /// Isolate actors: name → SendPort.
  final Map<String, SendPort> _isolateActors = {};

  /// Cached IsolateActorRefs.
  final Map<String, IsolateActorRef> _isolateRefs = {};

  /// Swift actor names.
  final Set<String> _swiftActors = {};

  /// Factory for creating Swift actor references.
  ///
  /// This is set by PlatformBridge to decouple from Flutter dependencies.
  SwiftActorRefFactory? _swiftActorRefFactory;

  // ─────────────────────────────────────────────────────────────
  // ISOLATE COMMUNICATION
  // ─────────────────────────────────────────────────────────────

  /// ReceivePort for requests from worker isolates.
  ReceivePort? _lookupPort;

  /// Subscription for the lookup port.
  StreamSubscription<dynamic>? _lookupSubscription;

  /// Message factory for deserializing forwarded messages.
  Message? Function(String type, Map<String, dynamic> data)? _messageFactory;

  /// Whether the registry is running.
  bool _running = false;

  // ─────────────────────────────────────────────────────────────
  // CONSTRUCTION
  // ─────────────────────────────────────────────────────────────

  /// Create a unified registry.
  ///
  /// Call [start] to begin listening for isolate requests.
  UnifiedRegistry({
    Message? Function(String type, Map<String, dynamic> data)? messageFactory,
  }) : _messageFactory = messageFactory;

  /// SendPort for worker isolates to send lookup/forward requests.
  ///
  /// Pass this to [IsolateActor.spawn] so workers can communicate
  /// with the registry.
  SendPort get lookupPort {
    if (_lookupPort == null) {
      throw StateError('Registry not started. Call start() first.');
    }
    return _lookupPort!.sendPort;
  }

  /// Whether the registry is running.
  bool get isRunning => _running;

  // ─────────────────────────────────────────────────────────────
  // CONFIGURATION
  // ─────────────────────────────────────────────────────────────

  /// Set the Manager for same-isolate actor lookup.
  void setManager(Manager manager) {
    _manager = manager;
  }

  /// Set the factory for creating Swift actor references.
  ///
  /// This is typically set by PlatformBridge during initialization.
  /// Using a callback decouples the registry from Flutter dependencies.
  void setSwiftActorRefFactory(SwiftActorRefFactory factory) {
    _swiftActorRefFactory = factory;
  }

  /// Set the message factory for deserializing forwarded messages.
  void setMessageFactory(
    Message? Function(String type, Map<String, dynamic> data) factory,
  ) {
    _messageFactory = factory;
  }

  // ─────────────────────────────────────────────────────────────
  // LIFECYCLE
  // ─────────────────────────────────────────────────────────────

  /// Start listening for requests from worker isolates.
  void start() {
    if (_running) return;
    _running = true;

    _lookupPort = ReceivePort();
    _lookupSubscription = _lookupPort!.listen(_handleIsolateRequest);
  }

  /// Stop and clean up resources.
  void dispose() {
    _running = false;

    _lookupSubscription?.cancel();
    _lookupSubscription = null;

    _lookupPort?.close();
    _lookupPort = null;

    // Close isolate refs
    for (final ref in _isolateRefs.values) {
      ref.close();
    }
    _isolateRefs.clear();
    _isolateActors.clear();
    _swiftActors.clear();
  }

  // ─────────────────────────────────────────────────────────────
  // REGISTRATION
  // ─────────────────────────────────────────────────────────────

  /// Register an isolate actor's SendPort.
  ///
  /// Called by [IsolateActor.spawn] after the worker sends its port.
  void registerIsolateActor(String name, SendPort port) {
    if (_isolateActors.containsKey(name)) {
      throw StateError('Isolate actor already registered: $name');
    }
    _isolateActors[name] = port;
  }

  /// Unregister an isolate actor.
  ///
  /// Called when isolate shuts down.
  void unregisterIsolateActor(String name) {
    _isolateActors.remove(name);
    final ref = _isolateRefs.remove(name);
    ref?.close();
  }

  /// Register a Swift actor.
  ///
  /// Called when Swift invokes "registerActor" via Platform Channel.
  void registerSwiftActor(String name) {
    _swiftActors.add(name);
  }

  /// Unregister a Swift actor.
  void unregisterSwiftActor(String name) {
    _swiftActors.remove(name);
  }

  // ─────────────────────────────────────────────────────────────
  // LOOKUP (from main isolate)
  // ─────────────────────────────────────────────────────────────

  /// Look up an actor by name.
  ///
  /// Returns the appropriate ActorRef type based on where the actor lives:
  /// - [ManagerActorRef] for same-isolate actors
  /// - [IsolateActorRef] for worker isolate actors
  /// - [PlatformActorRef] for Swift actors
  ///
  /// Returns null if actor not found.
  ///
  /// [senderName] is used when creating PlatformActorRef for Swift actors.
  ActorRef? lookup(String name, {required String senderName}) {
    // 1. Check Manager actors (same isolate)
    if (_manager != null) {
      final ref = _manager!.getActor(name);
      if (ref != null) {
        return ref;
      }
    }

    // 2. Check isolate actors
    final isolatePort = _isolateActors[name];
    if (isolatePort != null) {
      return _isolateRefs.putIfAbsent(
        name,
        () => IsolateActorRef(name, isolatePort),
      );
    }

    // 3. Check Swift actors
    if (_swiftActors.contains(name)) {
      if (_swiftActorRefFactory == null) {
        print('[UnifiedRegistry] Swift actor $name found but no SwiftActorRefFactory');
        return null;
      }
      return _swiftActorRefFactory!(name, senderName);
    }

    return null;
  }

  /// Check if an actor exists in any context.
  bool hasActor(String name) {
    // Check Manager
    if (_manager?.getActor(name) != null) {
      return true;
    }

    // Check isolates
    if (_isolateActors.containsKey(name)) {
      return true;
    }

    // Check Swift
    return _swiftActors.contains(name);
  }

  /// Get the type of an actor.
  ///
  /// Returns 'manager', 'isolate', 'swift', or null if not found.
  String? getActorType(String name) {
    if (_manager?.getActor(name) != null) {
      return 'manager';
    }
    if (_isolateActors.containsKey(name)) {
      return 'isolate';
    }
    if (_swiftActors.contains(name)) {
      return 'swift';
    }
    return null;
  }

  /// Get all registered actor names.
  Set<String> get allActorNames {
    final names = <String>{};
    names.addAll(_isolateActors.keys);
    names.addAll(_swiftActors);
    // Note: Manager actors aren't easily enumerable without modifying Manager
    return names;
  }

  // ─────────────────────────────────────────────────────────────
  // ISOLATE REQUEST HANDLING
  // ─────────────────────────────────────────────────────────────

  /// Handle a request from a worker isolate.
  void _handleIsolateRequest(dynamic data) {
    if (data is! List) {
      print('[UnifiedRegistry] Invalid request format');
      return;
    }

    try {
      final request = RegistryRequest.fromSendable(data);

      if (request is RegistryLookupRequest) {
        _handleLookupRequest(request);
      } else if (request is RegistryForwardRequest) {
        _handleForwardRequest(request);
      } else if (request is RegistryRegisterRequest) {
        _handleRegisterRequest(request);
      }
    } catch (e) {
      print('[UnifiedRegistry] Error handling request: $e');
    }
  }

  /// Handle a lookup request from a worker isolate.
  void _handleLookupRequest(RegistryLookupRequest request) {
    RegistryLookupResponse response;

    // Check Manager actors
    if (_manager?.getActor(request.actorName) != null) {
      response = RegistryLookupResponse.manager(request.actorName);
    }
    // Check isolate actors
    else if (_isolateActors.containsKey(request.actorName)) {
      response = RegistryLookupResponse.isolate(
        request.actorName,
        _isolateActors[request.actorName]!,
      );
    }
    // Check Swift actors
    else if (_swiftActors.contains(request.actorName)) {
      response = RegistryLookupResponse.swift(request.actorName);
    }
    // Not found
    else {
      response = RegistryLookupResponse.notFound(request.actorName);
    }

    request.replyPort.send(response.toSendable());
  }

  /// Handle a forward request from a worker isolate.
  ///
  /// Routes the message to the appropriate target (Manager or Swift).
  void _handleForwardRequest(RegistryForwardRequest request) {
    // Find the target
    final ref = lookup(request.targetActor, senderName: request.senderActor);

    if (ref == null) {
      print('[UnifiedRegistry] Forward target not found: ${request.targetActor}');
      return;
    }

    // Deserialize the message
    final message = _messageFactory?.call(request.messageType, request.messageData);
    if (message == null) {
      print('[UnifiedRegistry] Failed to deserialize message: ${request.messageType}');
      return;
    }

    // Create sender ref if we have their port
    ActorRef? senderRef;
    if (request.senderPort != null) {
      senderRef = IsolateActorRef(request.senderActor, request.senderPort!);
    }

    // Send the message
    ref.send(message, senderRef);
  }

  /// Handle a registration request from a worker isolate.
  void _handleRegisterRequest(RegistryRegisterRequest request) {
    registerIsolateActor(request.actorName, request.actorPort);
  }
}

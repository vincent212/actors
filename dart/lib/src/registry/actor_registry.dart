import '../core/actor.dart';
import '../core/actor_ref.dart';
import '../core/message.dart';
import '../local/manager.dart';
import '../platform/platform_bridge.dart';
import '../platform/platform_actor_ref.dart';
import '../platform/platform_channel_transport.dart';
import 'unified_registry.dart';

/// Registration message for Swift actors.
class RegisterSwiftActorMessage extends Message {
  /// Name of the Swift actor to register.
  final String actorName;

  RegisterSwiftActorMessage(this.actorName);

  @override
  String get messageType => 'RegisterSwiftActorMessage';

  @override
  Map<String, dynamic> toMap() => {'actor_name': actorName};

  static RegisterSwiftActorMessage fromMap(Map<String, dynamic> data) {
    return RegisterSwiftActorMessage(data['actor_name'] as String);
  }
}

/// Unregistration message for Swift actors.
class UnregisterSwiftActorMessage extends Message {
  /// Name of the Swift actor to unregister.
  final String actorName;

  UnregisterSwiftActorMessage(this.actorName);

  @override
  String get messageType => 'UnregisterSwiftActorMessage';

  @override
  Map<String, dynamic> toMap() => {'actor_name': actorName};

  static UnregisterSwiftActorMessage fromMap(Map<String, dynamic> data) {
    return UnregisterSwiftActorMessage(data['actor_name'] as String);
  }
}

/// Lookup request message.
class LookupActorMessage extends Message {
  /// Name of the actor to look up.
  final String actorName;

  LookupActorMessage(this.actorName);

  @override
  String get messageType => 'LookupActorMessage';

  @override
  Map<String, dynamic> toMap() => {'actor_name': actorName};

  static LookupActorMessage fromMap(Map<String, dynamic> data) {
    return LookupActorMessage(data['actor_name'] as String);
  }
}

/// Lookup response message.
class LookupResultMessage extends Message {
  /// Name of the actor that was looked up.
  final String actorName;

  /// Whether the actor was found.
  final bool found;

  /// Type of actor: 'local', 'platform', or 'not_found'.
  final String actorType;

  LookupResultMessage(this.actorName, this.found, this.actorType);

  @override
  String get messageType => 'LookupResultMessage';

  @override
  Map<String, dynamic> toMap() => {
        'actor_name': actorName,
        'found': found,
        'actor_type': actorType,
      };

  static LookupResultMessage fromMap(Map<String, dynamic> data) {
    return LookupResultMessage(
      data['actor_name'] as String,
      data['found'] as bool,
      data['actor_type'] as String,
    );
  }
}

/// Dart-based actor registry that runs on iOS/Android.
///
/// Tracks both local Dart actors and platform Swift actors.
/// Provides centralized actor discovery for the hybrid Flutter/iOS app.
class ActorRegistry extends Actor {
  /// The manager for local Dart actors.
  Manager? _localManager;

  /// The platform bridge for Swift actors.
  PlatformBridge? _platformBridge;

  /// Registered Swift actor names.
  final Set<String> _swiftActors = {};

  /// Creates an actor registry.
  ActorRegistry() : super('registry');

  /// Set the local manager reference.
  void setLocalManager(Manager manager) {
    _localManager = manager;
  }

  /// Set the platform bridge reference.
  void setPlatformBridge(PlatformBridge bridge) {
    _platformBridge = bridge;
  }

  /// Register a Swift actor.
  void registerSwiftActor(String name) {
    _swiftActors.add(name);
    _platformBridge?.registerSwiftActor(name);
  }

  /// Unregister a Swift actor.
  void unregisterSwiftActor(String name) {
    _swiftActors.remove(name);
    _platformBridge?.unregisterSwiftActor(name);
  }

  /// Check if an actor exists (local or platform).
  bool hasActor(String name) {
    // Check local actors
    if (_localManager?.getActor(name) != null) {
      return true;
    }
    // Check Swift actors
    return _swiftActors.contains(name);
  }

  /// Get an actor reference by name.
  ///
  /// Returns a local ActorRef for Dart actors, or a PlatformActorRef
  /// for Swift actors. Returns null if not found.
  ///
  /// [senderName] is used to identify the sender when creating
  /// PlatformActorRef instances.
  ActorRef? lookup(String name, {String senderName = 'registry'}) {
    // First check local actors
    final localRef = _localManager?.getActor(name);
    if (localRef != null) {
      return localRef;
    }

    // Then check Swift actors
    if (_swiftActors.contains(name)) {
      return _platformBridge?.getSwiftActorRef(name, senderName);
    }

    return null;
  }

  /// Get all registered actor names.
  List<String> get allActorNames {
    final names = <String>{};

    // Add local actor names - need to iterate through manager
    // Since Manager doesn't expose actor names directly, we track via spawns

    // Add Swift actor names
    names.addAll(_swiftActors);

    return names.toList();
  }

  /// Get all Swift actor names.
  List<String> get swiftActorNames => _swiftActors.toList();

  @override
  void receive(Message message) {
    if (message is RegisterSwiftActorMessage) {
      registerSwiftActor(message.actorName);
    } else if (message is UnregisterSwiftActorMessage) {
      unregisterSwiftActor(message.actorName);
    } else if (message is LookupActorMessage) {
      final ref = lookup(message.actorName);
      String actorType;
      if (ref == null) {
        actorType = 'not_found';
      } else if (ref is PlatformActorRef) {
        actorType = 'platform';
      } else {
        actorType = 'local';
      }
      reply(LookupResultMessage(message.actorName, ref != null, actorType));
    }
  }
}

/// Convenience class for creating a hybrid Dart/Swift actor system.
///
/// Sets up the Manager, PlatformBridge, and UnifiedRegistry together.
/// Supports actors running in:
/// - **Manager** (same isolate)
/// - **Worker isolates** (via SendPort)
/// - **Swift** (via Platform Channels)
class HybridActorSystem {
  /// The local Dart manager.
  final Manager manager;

  /// The platform bridge.
  late final PlatformBridge platformBridge;

  /// The unified registry for all actor types.
  late final UnifiedRegistry registry;

  /// Message factory for deserializing messages.
  final Message? Function(String type, Map<String, dynamic> data) _factory;

  /// Whether the system is initialized.
  bool _initialized = false;

  /// Creates a hybrid actor system.
  HybridActorSystem({
    required Message? Function(String type, Map<String, dynamic> data) factory,
    String? endpoint,
    String? groupId,
  })  : manager = Manager(endpoint: endpoint, groupId: groupId),
        _factory = factory;

  /// Initialize the hybrid actor system.
  ///
  /// Sets up the unified registry, manager, and platform bridge.
  Future<void> initialize() async {
    if (_initialized) return;
    _initialized = true;

    // Create unified registry
    registry = UnifiedRegistry(messageFactory: _factory);
    registry.start();

    // Connect manager to registry
    registry.setManager(manager);

    // Create platform transport and bridge
    // PlatformBridge registers itself with registry in constructor
    final transport = _createPlatformTransport();
    platformBridge = PlatformBridge(transport, registry);

    // Initialize platform bridge
    await platformBridge.initialize();
  }

  /// Dispose the hybrid actor system.
  void dispose() {
    platformBridge.dispose();
    registry.dispose();
    manager.stop();
  }

  /// Spawn a local Dart actor (in the Manager).
  ActorRef spawn(Actor actor) {
    return manager.spawn(actor);
  }

  /// Get an actor reference by name.
  ///
  /// Looks up actors in Manager, Isolates, and Swift.
  ActorRef? lookup(String name, {String senderName = 'system'}) {
    return registry.lookup(name, senderName: senderName);
  }

  /// Register a Swift actor.
  void registerSwiftActor(String name) {
    registry.registerSwiftActor(name);
  }

  /// Run the actor system until stopped.
  Future<void> run() async {
    await manager.run();
  }

  /// Stop the actor system.
  void stop() {
    manager.stop();
  }

  /// Create platform transport.
  PlatformChannelTransport _createPlatformTransport() {
    return PlatformChannelTransport(_factory);
  }
}

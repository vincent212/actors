import 'dart:async';
import 'dart:isolate';

import '../core/message.dart';
import '../isolate/isolate_envelope.dart';
import 'registry_messages.dart';

/// Proxy for worker isolates to communicate with the UnifiedRegistry.
///
/// This class is used inside worker isolates to:
/// 1. Look up other actors (returns their location/type)
/// 2. Send messages to actors that can't be reached directly
///
/// ## Usage
///
/// ```dart
/// class MyWorkerActor extends Actor {
///   late final IsolateRegistryProxy registry;
///
///   void setRegistryPort(SendPort port) {
///     registry = IsolateRegistryProxy(port);
///   }
///
///   @override
///   void receive(Message msg) async {
///     // Look up another actor
///     final info = await registry.lookup('targetActor');
///
///     if (info?.sendPort != null) {
///       // Direct isolate-to-isolate
///       registry.sendDirect(info!.sendPort!, msg, name);
///     } else if (info != null) {
///       // Route through main isolate (Manager or Swift)
///       registry.sendMessage(
///         target: 'targetActor',
///         sender: name,
///         message: msg,
///       );
///     }
///   }
/// }
/// ```
class IsolateRegistryProxy {
  /// SendPort to the registry in main isolate.
  final SendPort _registryPort;

  /// This actor's SendPort (for replies).
  final SendPort _selfPort;

  /// Cache of known isolate actor SendPorts.
  final Map<String, SendPort> _portCache = {};

  /// Create a registry proxy.
  ///
  /// [registryPort] - SendPort to the UnifiedRegistry in main isolate.
  /// [selfPort] - This actor's SendPort for receiving replies.
  IsolateRegistryProxy(this._registryPort, this._selfPort);

  /// Look up an actor by name.
  ///
  /// Returns information about where the actor lives:
  /// - `actorType: 'manager'` - Same isolate as registry, use sendMessage()
  /// - `actorType: 'isolate'` - Another isolate, sendPort is provided
  /// - `actorType: 'swift'` - Native iOS, use sendMessage()
  ///
  /// Returns null if actor not found.
  Future<RegistryLookupResponse?> lookup(String actorName) async {
    // Create a one-time receive port for the response
    final replyPort = ReceivePort();
    final completer = Completer<RegistryLookupResponse>();

    // Listen for response
    replyPort.listen((dynamic data) {
      if (data is List) {
        final response = RegistryLookupResponse.fromSendable(data);
        completer.complete(response);
        replyPort.close();
      }
    });

    // Send lookup request
    final request = RegistryLookupRequest(actorName, replyPort.sendPort);
    _registryPort.send(request.toSendable());

    // Wait for response
    final response = await completer.future;

    // Cache SendPort if it's an isolate actor
    if (response.found && response.sendPort != null) {
      _portCache[actorName] = response.sendPort!;
    }

    return response.found ? response : null;
  }

  /// Check if we have a cached SendPort for an actor.
  SendPort? getCachedPort(String actorName) => _portCache[actorName];

  /// Send a message directly to another isolate actor.
  ///
  /// Use this when you have the target's SendPort (from lookup or cache).
  /// This is more efficient than sendMessage() because it bypasses the registry.
  void sendDirect(
    SendPort targetPort,
    Message message,
    String senderName,
  ) {
    final envelope = IsolateEnvelope(
      message: message,
      senderName: senderName,
      senderPort: _selfPort,
    );
    targetPort.send(envelope.toSendable());
  }

  /// Send a message through the registry.
  ///
  /// Use this when:
  /// - Target is a Manager actor (same isolate as registry)
  /// - Target is a Swift actor (Platform Channel)
  /// - You don't have the target's SendPort cached
  ///
  /// The registry will route the message appropriately.
  void sendMessage({
    required String target,
    required String sender,
    required Message message,
  }) {
    final request = RegistryForwardRequest(
      targetActor: target,
      senderActor: sender,
      senderPort: _selfPort,
      messageType: message.messageType,
      messageData: message.toMap(),
    );
    _registryPort.send(request.toSendable());
  }

  /// Send to an actor, automatically choosing direct or routed.
  ///
  /// If we have a cached SendPort, sends directly.
  /// Otherwise, routes through the registry.
  Future<void> send({
    required String target,
    required String sender,
    required Message message,
  }) async {
    // Check cache first
    final cachedPort = _portCache[target];
    if (cachedPort != null) {
      sendDirect(cachedPort, message, sender);
      return;
    }

    // Look up and decide
    final info = await lookup(target);
    if (info == null) {
      print('[IsolateRegistryProxy] Actor not found: $target');
      return;
    }

    if (info.sendPort != null) {
      // Isolate actor - send directly
      sendDirect(info.sendPort!, message, sender);
    } else {
      // Manager or Swift - route through registry
      sendMessage(target: target, sender: sender, message: message);
    }
  }

  /// Clear the cached SendPort for an actor.
  ///
  /// Call this if you know an isolate actor has shut down.
  void invalidateCache(String actorName) {
    _portCache.remove(actorName);
  }

  /// Clear all cached SendPorts.
  void clearCache() {
    _portCache.clear();
  }
}

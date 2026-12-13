import '../core/actor_ref.dart';
import '../core/message.dart';
import '../registry/unified_registry.dart';
import 'platform_channel_transport.dart';
import 'platform_actor_ref.dart';

/// Bridge between Platform Channels and the Dart actor system.
///
/// Routes messages from Swift to local Dart actors (Manager or Isolate)
/// and provides PlatformActorRef instances for sending to Swift actors.
///
/// Works in conjunction with [UnifiedRegistry] to provide cross-platform
/// actor discovery and message routing.
class PlatformBridge {
  /// The platform channel transport.
  final PlatformChannelTransport _transport;

  /// The unified registry for actor lookups.
  final UnifiedRegistry _registry;

  /// Creates a platform bridge.
  ///
  /// [transport] - Platform channel transport for Swift communication.
  /// [registry] - Unified registry for actor lookups.
  PlatformBridge(this._transport, this._registry) {
    _transport.setMessageCallback(_handleIncomingMessage);
    // Register Swift actor ref factory with registry
    _registry.setSwiftActorRefFactory(getSwiftActorRef);
  }

  /// Initialize the bridge.
  Future<void> initialize() async {
    await _transport.initialize();
  }

  /// Dispose the bridge.
  void dispose() {
    _transport.dispose();
  }

  /// Register a Swift actor.
  ///
  /// This is called when a Swift actor registers itself with the Dart registry.
  /// Delegates to [UnifiedRegistry] so the actor is discoverable from all contexts.
  void registerSwiftActor(String name) {
    _registry.registerSwiftActor(name);
  }

  /// Unregister a Swift actor.
  void unregisterSwiftActor(String name) {
    _registry.unregisterSwiftActor(name);
  }

  /// Get a reference to a Swift actor.
  ///
  /// Creates a [PlatformActorRef] for sending messages to Swift.
  /// This is called by [UnifiedRegistry.lookup] when the actor is found in Swift.
  ActorRef getSwiftActorRef(String name, String localActorName) {
    return PlatformActorRef(name, _transport, localActorName);
  }

  /// Handle incoming messages from Swift.
  ///
  /// Looks up the receiver in the unified registry (could be Manager or Isolate actor)
  /// and forwards the message with a PlatformActorRef for the sender.
  void _handleIncomingMessage(
    String senderActor,
    String senderEndpoint,
    String receiver,
    Message message,
  ) {
    // Find the local actor (Manager or Isolate)
    final localRef = _registry.lookup(receiver, senderName: senderActor);
    if (localRef == null) {
      print('[PlatformBridge] No actor found for receiver: $receiver');
      return;
    }

    // Create a PlatformActorRef for the sender so replies go back to Swift
    final senderRef = PlatformActorRef(senderActor, _transport, receiver);

    // Send the message to the local actor
    localRef.send(message, senderRef);
  }
}

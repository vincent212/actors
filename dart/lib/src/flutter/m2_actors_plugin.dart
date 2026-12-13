import '../core/actor.dart';
import '../core/actor_ref.dart';
import '../core/message.dart';
import '../local/manager.dart';
import '../registry/actor_registry.dart';
import '../registry/unified_registry.dart';

// Re-export commonly used types for convenience
export '../core/actor.dart';
export '../core/actor_ref.dart';
export '../core/message.dart';
export '../local/manager.dart';
export '../platform/platform_actor_ref.dart';
export '../registry/actor_registry.dart';
export '../registry/unified_registry.dart';
export '../generated/messages.dart';

/// M2 Actors Flutter plugin.
///
/// This plugin provides a unified interface for creating hybrid Flutter/iOS
/// actor systems where Dart actors can communicate with Swift actors via
/// Platform Channels.
///
/// ## Setup
///
/// ```dart
/// // In your Flutter app's main.dart
/// void main() async {
///   WidgetsFlutterBinding.ensureInitialized();
///
///   // Create the actor system
///   final actorSystem = await M2ActorsPlugin.initialize(
///     factory: (type, data) {
///       // Register your message types
///       switch (type) {
///         case 'PingMessage':
///           return PingMessage.fromMap(data);
///         case 'PongMessage':
///           return PongMessage.fromMap(data);
///         default:
///           return null;
///       }
///     },
///   );
///
///   // Spawn Dart actors
///   final myActor = MyDartActor('my_dart_actor');
///   actorSystem.spawn(myActor);
///
///   // Get reference to Swift actor
///   final swiftActor = actorSystem.getSwiftActorRef('my_swift_actor');
///
///   // Send messages between Dart and Swift
///   swiftActor.send(PingMessage(1, 'dart'), myActor.selfRef);
///
///   runApp(MyApp(actorSystem: actorSystem));
/// }
/// ```
class M2ActorsPlugin {
  /// The hybrid actor system.
  final HybridActorSystem _actorSystem;

  /// Private constructor.
  M2ActorsPlugin._(this._actorSystem);

  /// Initialize the M2 Actors plugin.
  ///
  /// This creates a hybrid actor system with Platform Channel support
  /// for communicating with Swift actors.
  ///
  /// [factory] is a function that creates Message instances from type name
  /// and data map.
  static Future<M2ActorsPlugin> initialize({
    required Message? Function(String type, Map<String, dynamic> data) factory,
    String? endpoint,
    String? groupId,
  }) async {
    final actorSystem = HybridActorSystem(
      factory: factory,
      endpoint: endpoint,
      groupId: groupId,
    );

    await actorSystem.initialize();

    return M2ActorsPlugin._(actorSystem);
  }

  /// Get the underlying Manager for direct access.
  Manager get manager => _actorSystem.manager;

  /// Get the unified registry for actor lookups.
  UnifiedRegistry get registry => _actorSystem.registry;

  /// Spawn a local Dart actor.
  ActorRef spawn(Actor actor) {
    return _actorSystem.spawn(actor);
  }

  /// Look up an actor by name (local or Swift).
  ActorRef? lookup(String name, {String senderName = 'plugin'}) {
    return _actorSystem.lookup(name, senderName: senderName);
  }

  /// Get a reference to a Swift actor.
  ///
  /// [name] is the Swift actor's name.
  /// [senderName] is the Dart actor sending messages.
  ActorRef getSwiftActorRef(String name, {String senderName = 'plugin'}) {
    return _actorSystem.platformBridge.getSwiftActorRef(name, senderName);
  }

  /// Register a Swift actor.
  ///
  /// This is typically called automatically when a Swift actor registers
  /// itself via Platform Channels.
  void registerSwiftActor(String name) {
    _actorSystem.registerSwiftActor(name);
  }

  /// Run the actor system until stopped.
  ///
  /// This is typically called after setting up actors.
  Future<void> run() async {
    await _actorSystem.run();
  }

  /// Stop the actor system.
  void stop() {
    _actorSystem.stop();
  }

  /// Dispose the plugin.
  void dispose() {
    _actorSystem.dispose();
  }
}

import 'dart:async';
import 'dart:isolate';
import '../core/actor.dart';
import '../core/message.dart';
import '../remote/message_factory.dart';
import 'isolate_actor_ref.dart';
import 'isolate_envelope.dart';
import 'local_registry.dart';

/// Configuration for spawning an IsolateActor.
class IsolateActorConfig {
  final String name;
  final SendPort mainSendPort;
  final MessageFactory messageFactory;

  IsolateActorConfig({
    required this.name,
    required this.mainSendPort,
    required this.messageFactory,
  });
}

/// Spawns and manages an actor running in its own isolate.
///
/// Each IsolateActor runs in a dedicated Dart isolate, providing true
/// parallelism for CPU-bound work. Communication happens via SendPort/ReceivePort.
///
/// ## Example
///
/// ```dart
/// class MyActor extends Actor {
///   MyActor(String name) : super(name);
///
///   @override
///   void receive(Message msg) {
///     if (msg is PingMessage) {
///       print('Received ping: ${msg.count}');
///       reply(PongMessage(msg.count, name));
///     }
///   }
/// }
///
/// // Spawn in isolate
/// final handle = await IsolateActor.spawn(
///   'myActor',
///   () => MyActor('myActor'),
///   registry,
///   messageFactory,
/// );
///
/// // Send messages
/// handle.ref.send(PingMessage(1, 'main'), null);
///
/// // Shutdown
/// await handle.shutdown();
/// ```
class IsolateActor {
  /// The actor name.
  final String name;

  /// The spawned isolate.
  final Isolate _isolate;

  /// ReceivePort for communication with the isolate.
  final ReceivePort _receivePort;

  /// Reference to send messages to this actor.
  final IsolateActorRef ref;

  /// Completer for shutdown acknowledgment.
  final Completer<void> _shutdownCompleter = Completer<void>();

  IsolateActor._({
    required this.name,
    required Isolate isolate,
    required ReceivePort receivePort,
    required SendPort actorSendPort,
  })  : _isolate = isolate,
        _receivePort = receivePort,
        ref = IsolateActorRef(name, actorSendPort);

  /// Spawns an actor in a new isolate.
  ///
  /// [name] - Unique actor name.
  /// [actorFactory] - Function that creates the Actor instance.
  ///                  Must be a top-level or static function.
  /// [registry] - LocalRegistry to register the actor's SendPort.
  /// [messageFactory] - Factory for deserializing messages.
  ///
  /// Returns an [IsolateActor] handle for managing the actor.
  static Future<IsolateActor> spawn<T extends Actor>(
    String name,
    T Function() actorFactory,
    LocalRegistry registry,
    MessageFactory messageFactory,
  ) async {
    final receivePort = ReceivePort();
    final completer = Completer<SendPort>();

    // Listen for the actor's SendPort
    receivePort.listen((dynamic data) {
      if (data is SendPort && !completer.isCompleted) {
        completer.complete(data);
      }
    });

    // Spawn the isolate
    final isolate = await Isolate.spawn(
      _isolateEntry,
      _IsolateSpawnMessage(
        name: name,
        actorFactory: actorFactory,
        mainSendPort: receivePort.sendPort,
        messageFactory: messageFactory,
      ),
    );

    // Wait for the actor's SendPort
    final actorSendPort = await completer.future;

    // Register with local registry
    registry.register(name, actorSendPort);

    return IsolateActor._(
      name: name,
      isolate: isolate,
      receivePort: receivePort,
      actorSendPort: actorSendPort,
    );
  }

  /// Shuts down the actor isolate.
  Future<void> shutdown() async {
    // Send shutdown message
    ref.send(ShutdownMessage(), null);

    // Give actor time to process shutdown
    await Future.delayed(Duration(milliseconds: 10));

    // Kill the isolate
    _isolate.kill(priority: Isolate.beforeNextEvent);

    // Close ports
    ref.close();
    _receivePort.close();
  }

  /// Entry point for the spawned isolate.
  static void _isolateEntry(_IsolateSpawnMessage msg) {
    _runActorInIsolate(
      msg.name,
      msg.actorFactory,
      msg.mainSendPort,
      msg.messageFactory,
    );
  }

  /// Runs the actor's message loop in the isolate.
  static void _runActorInIsolate(
    String name,
    Actor Function() actorFactory,
    SendPort mainSendPort,
    MessageFactory messageFactory,
  ) {
    final actor = actorFactory();
    final receivePort = ReceivePort();

    // Send our SendPort back to main isolate
    mainSendPort.send(receivePort.sendPort);

    // Initialize actor
    actor.init();

    // Process messages
    receivePort.listen((dynamic data) {
      if (data is List) {
        final envelope = IsolateEnvelope.fromSendable(data);
        final message = envelope.toMessage(messageFactory);

        // Handle shutdown
        if (message is ShutdownMessage) {
          actor.shutdown();
          receivePort.close();
          return;
        }

        // Set up sender context for replies
        if (envelope.senderPort != null) {
          actor.senderRef = IsolateActorRef(
            envelope.senderName ?? 'unknown',
            envelope.senderPort!,
          );
        }

        try {
          // Process the message
          actor.receive(message);

          // Handle fastSend reply
          if (envelope.expectsReply) {
            final reply = IsolateReply(envelope.requestId!, null);
            envelope.replyPort!.send(reply);
          }
        } catch (e) {
          // Send error reply for fastSend
          if (envelope.expectsReply) {
            final reply = IsolateReply(envelope.requestId!, null, e);
            envelope.replyPort!.send(reply);
          }
        } finally {
          actor.senderRef = null;
        }
      }
    });
  }
}

/// Message to spawn an isolate actor.
class _IsolateSpawnMessage {
  final String name;
  final Actor Function() actorFactory;
  final SendPort mainSendPort;
  final MessageFactory messageFactory;

  _IsolateSpawnMessage({
    required this.name,
    required this.actorFactory,
    required this.mainSendPort,
    required this.messageFactory,
  });
}

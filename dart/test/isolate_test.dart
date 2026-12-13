import 'dart:async';
import 'dart:isolate';
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

// ============================================================================
// Test Actors
// ============================================================================

/// Simple actor that records received messages.
class RecorderActor extends Actor {
  final List<Message> received = [];

  RecorderActor(String name) : super(name);

  @override
  void receive(Message msg) {
    received.add(msg);
  }
}

/// Actor that echoes PingMessage back as PongMessage.
class EchoActor extends Actor {
  EchoActor(String name) : super(name);

  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      reply(PongMessage(msg.count, name));
    }
  }
}

/// Actor that increments a counter on each ping.
class CounterActor extends Actor {
  int count = 0;

  CounterActor(String name) : super(name);

  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      count++;
      reply(PongMessage(count, name));
    }
  }
}

/// Actor that does CPU-bound work (simulated).
class WorkerActor extends Actor {
  WorkerActor(String name) : super(name);

  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      // Simulate CPU work
      int sum = 0;
      for (int i = 0; i < msg.count; i++) {
        sum += i;
      }
      reply(PongMessage(sum, name));
    }
  }
}

/// Actor that forwards messages to another actor.
class ForwarderActor extends Actor {
  final String targetName;
  ActorRef? targetRef;

  ForwarderActor(String name, this.targetName) : super(name);

  void setTarget(ActorRef ref) {
    targetRef = ref;
  }

  @override
  void receive(Message msg) {
    if (msg is PingMessage && targetRef != null) {
      targetRef!.send(msg, senderRef);
    }
  }
}

// ============================================================================
// Test MessageFactory
// ============================================================================

class TestMessageFactory extends MessageFactory {
  @override
  Message fromMap(Map<String, dynamic> map) {
    final type = map['type'] as String;
    switch (type) {
      case 'Start':
        return StartMessage();
      case 'Shutdown':
        return ShutdownMessage();
      case 'Ping':
        return PingMessage.fromMap(map);
      case 'Pong':
        return PongMessage.fromMap(map);
      default:
        throw ArgumentError('Unknown message type: $type');
    }
  }
}

// ============================================================================
// LocalRegistry Tests
// ============================================================================

void main() {
  group('LocalRegistry', () {
    test('register and lookup local actor', () async {
      final registry = LocalRegistry();
      final receivePort = ReceivePort();

      registry.register('testActor', receivePort.sendPort);

      expect(registry.contains('testActor'), isTrue);
      expect(registry.names, contains('testActor'));

      final ref = await registry.lookup('testActor');
      expect(ref, isNotNull);
      expect(ref, isA<IsolateActorRef>());
      expect(ref!.name, equals('testActor'));

      receivePort.close();
      registry.close();
    });

    test('lookup returns null for unknown actor', () async {
      final registry = LocalRegistry();

      final ref = await registry.lookup('nonexistent');
      expect(ref, isNull);

      registry.close();
    });

    test('register throws on duplicate name', () {
      final registry = LocalRegistry();
      final port1 = ReceivePort();
      final port2 = ReceivePort();

      registry.register('actor', port1.sendPort);

      expect(
        () => registry.register('actor', port2.sendPort),
        throwsArgumentError,
      );

      port1.close();
      port2.close();
      registry.close();
    });

    test('unregister removes actor', () async {
      final registry = LocalRegistry();
      final receivePort = ReceivePort();

      registry.register('actor', receivePort.sendPort);
      expect(registry.contains('actor'), isTrue);

      final removed = registry.unregister('actor');
      expect(removed, isTrue);
      expect(registry.contains('actor'), isFalse);

      final ref = await registry.lookup('actor');
      expect(ref, isNull);

      receivePort.close();
      registry.close();
    });

    test('unregister returns false for unknown actor', () {
      final registry = LocalRegistry();

      final removed = registry.unregister('nonexistent');
      expect(removed, isFalse);

      registry.close();
    });

    test('lookupLocal returns null without global fallback', () {
      final registry = LocalRegistry(fallbackToGlobal: false);

      final ref = registry.lookupLocal('nonexistent');
      expect(ref, isNull);

      registry.close();
    });

    test('lookupLocal returns ref for local actor', () {
      final registry = LocalRegistry();
      final receivePort = ReceivePort();

      registry.register('actor', receivePort.sendPort);

      final ref = registry.lookupLocal('actor');
      expect(ref, isNotNull);
      expect(ref!.name, equals('actor'));

      receivePort.close();
      registry.close();
    });

    test('caches IsolateActorRef instances', () async {
      final registry = LocalRegistry();
      final receivePort = ReceivePort();

      registry.register('actor', receivePort.sendPort);

      final ref1 = await registry.lookup('actor');
      final ref2 = await registry.lookup('actor');

      expect(identical(ref1, ref2), isTrue);

      receivePort.close();
      registry.close();
    });

    test('close clears all actors and refs', () {
      final registry = LocalRegistry();
      final port1 = ReceivePort();
      final port2 = ReceivePort();

      registry.register('actor1', port1.sendPort);
      registry.register('actor2', port2.sendPort);

      registry.close();

      expect(registry.names, isEmpty);
      expect(registry.contains('actor1'), isFalse);
      expect(registry.contains('actor2'), isFalse);

      port1.close();
      port2.close();
    });
  });

  // ==========================================================================
  // IsolateActorRef Tests
  // ==========================================================================

  group('IsolateActorRef', () {
    test('send delivers message to isolate', () async {
      final receivePort = ReceivePort();
      final completer = Completer<IsolateEnvelope>();

      receivePort.listen((data) {
        if (data is List) {
          completer.complete(IsolateEnvelope.fromSendable(data));
        }
      });

      final ref = IsolateActorRef('target', receivePort.sendPort);
      ref.send(PingMessage(42, 'sender'), null);

      final envelope = await completer.future.timeout(Duration(seconds: 1));
      expect(envelope.messageType, equals('PingMessage'));
      expect(envelope.messageData['count'], equals(42));

      ref.close();
      receivePort.close();
    });

    test('fastSend returns future', () async {
      final receivePort = ReceivePort();
      final factory = TestMessageFactory();

      receivePort.listen((data) {
        if (data is List) {
          final envelope = IsolateEnvelope.fromSendable(data);
          if (envelope.expectsReply) {
            // Send reply
            final reply = IsolateReply(envelope.requestId!, PongMessage(99, 'responder'));
            envelope.replyPort!.send(reply);
          }
        }
      });

      final ref = IsolateActorRef('target', receivePort.sendPort);
      final replyFuture = ref.fastSend(PingMessage(1, 'sender'), null);

      final reply = await replyFuture.timeout(Duration(seconds: 1));
      expect(reply, isA<PongMessage>());
      expect((reply as PongMessage).count, equals(99));

      ref.close();
      receivePort.close();
    });

    test('close completes pending fastSend with error', () async {
      final receivePort = ReceivePort();
      // Don't respond to messages

      final ref = IsolateActorRef('target', receivePort.sendPort);
      final replyFuture = ref.fastSend(PingMessage(1, 'sender'), null);

      // Close before reply
      ref.close();

      expect(
        () => replyFuture.timeout(Duration(milliseconds: 100)),
        throwsA(isA<StateError>()),
      );

      receivePort.close();
    });
  });

  // ==========================================================================
  // IsolateEnvelope Tests
  // ==========================================================================

  group('IsolateEnvelope', () {
    test('serializes and deserializes correctly', () {
      final factory = TestMessageFactory();
      final original = IsolateEnvelope(
        message: PingMessage(42, 'sender'),
        senderName: 'sender',
        senderPort: null,
        requestId: 123,
        replyPort: null,
      );

      final sendable = original.toSendable();
      final restored = IsolateEnvelope.fromSendable(sendable);

      expect(restored.messageType, equals('PingMessage'));
      expect(restored.senderName, equals('sender'));
      expect(restored.requestId, equals(123));

      final msg = restored.toMessage(factory);
      expect(msg, isA<PingMessage>());
      expect((msg as PingMessage).count, equals(42));
    });

    test('expectsReply is true when replyPort and requestId are set', () {
      final replyPort = ReceivePort();

      final envelope = IsolateEnvelope(
        message: PingMessage(1, 'sender'),
        requestId: 1,
        replyPort: replyPort.sendPort,
      );

      expect(envelope.expectsReply, isTrue);

      replyPort.close();
    });

    test('expectsReply is false when replyPort is null', () {
      final envelope = IsolateEnvelope(
        message: PingMessage(1, 'sender'),
        requestId: 1,
        replyPort: null,
      );

      expect(envelope.expectsReply, isFalse);
    });
  });

  // ==========================================================================
  // IsolateActor Tests
  // ==========================================================================

  group('IsolateActor', () {
    late LocalRegistry registry;
    late MessageFactory factory;

    setUp(() {
      registry = LocalRegistry();
      factory = TestMessageFactory();
    });

    tearDown(() {
      registry.close();
    });

    test('spawn creates actor in isolate', () async {
      final handle = await IsolateActor.spawn(
        'echoActor',
        () => EchoActor('echoActor'),
        registry,
        factory,
      );

      expect(handle.name, equals('echoActor'));
      expect(handle.ref, isNotNull);
      expect(registry.contains('echoActor'), isTrue);

      await handle.shutdown();
    });

    test('actor receives messages', () async {
      final handle = await IsolateActor.spawn(
        'echoActor',
        () => EchoActor('echoActor'),
        registry,
        factory,
      );

      // Send message and wait for processing
      handle.ref.send(PingMessage(1, 'test'), null);
      await Future.delayed(Duration(milliseconds: 50));

      await handle.shutdown();
    });

    test('multiple actors in parallel', () async {
      final handles = await Future.wait([
        IsolateActor.spawn('actor1', () => CounterActor('actor1'), registry, factory),
        IsolateActor.spawn('actor2', () => CounterActor('actor2'), registry, factory),
        IsolateActor.spawn('actor3', () => CounterActor('actor3'), registry, factory),
      ]);

      expect(handles.length, equals(3));
      expect(registry.names, containsAll(['actor1', 'actor2', 'actor3']));

      // Send messages to all actors
      for (final handle in handles) {
        handle.ref.send(PingMessage(1, 'test'), null);
      }

      await Future.delayed(Duration(milliseconds: 50));

      for (final handle in handles) {
        await handle.shutdown();
      }
    });

    test('shutdown stops actor', () async {
      final handle = await IsolateActor.spawn(
        'actor',
        () => RecorderActor('actor'),
        registry,
        factory,
      );

      await handle.shutdown();

      // Actor should be unresponsive after shutdown
      // (we can't easily verify this without more infrastructure)
    });

    test('cpu-bound work runs in parallel', () async {
      // Spawn multiple worker actors
      final workers = await Future.wait([
        IsolateActor.spawn('worker1', () => WorkerActor('worker1'), registry, factory),
        IsolateActor.spawn('worker2', () => WorkerActor('worker2'), registry, factory),
      ]);

      // Send work to both
      final stopwatch = Stopwatch()..start();

      workers[0].ref.send(PingMessage(1000000, 'test'), null);
      workers[1].ref.send(PingMessage(1000000, 'test'), null);

      await Future.delayed(Duration(milliseconds: 100));
      stopwatch.stop();

      // Both should run in parallel (not sequentially)
      // We can't easily verify timing, but at least verify no crash

      for (final worker in workers) {
        await worker.shutdown();
      }
    });
  });

  // ==========================================================================
  // Integration Tests
  // ==========================================================================

  group('Integration', () {
    late LocalRegistry registry;
    late MessageFactory factory;

    setUp(() {
      registry = LocalRegistry();
      factory = TestMessageFactory();
    });

    tearDown(() {
      registry.close();
    });

    test('lookup actor spawned in isolate', () async {
      final handle = await IsolateActor.spawn(
        'myActor',
        () => EchoActor('myActor'),
        registry,
        factory,
      );

      final ref = await registry.lookup('myActor');
      expect(ref, isNotNull);
      expect(ref!.name, equals('myActor'));

      await handle.shutdown();
    });

    test('send between isolate actors via registry lookup', () async {
      // Spawn two actors
      final actor1 = await IsolateActor.spawn(
        'sender',
        () => RecorderActor('sender'),
        registry,
        factory,
      );

      final actor2 = await IsolateActor.spawn(
        'receiver',
        () => EchoActor('receiver'),
        registry,
        factory,
      );

      // Lookup receiver from registry
      final receiverRef = await registry.lookup('receiver');
      expect(receiverRef, isNotNull);

      // Send message
      receiverRef!.send(PingMessage(42, 'sender'), actor1.ref);

      await Future.delayed(Duration(milliseconds: 50));

      await actor1.shutdown();
      await actor2.shutdown();
    });

    test('manager and isolate actors coexist', () async {
      // Create a manager for local actors
      final manager = Manager();
      final localActor = RecorderActor('localActor');
      final localRef = manager.spawn(localActor);

      // Spawn an isolate actor
      final isolateHandle = await IsolateActor.spawn(
        'isolateActor',
        () => EchoActor('isolateActor'),
        registry,
        factory,
      );

      // Both should be accessible
      expect(localRef.name, equals('localActor'));
      expect(isolateHandle.ref.name, equals('isolateActor'));

      // Local actor via Manager
      localRef.send(PingMessage(1, 'test'), null);
      manager.runOnce(); // Process Start
      manager.runOnce(); // Process Ping

      expect(localActor.received.length, equals(2)); // Start + Ping

      // Isolate actor via registry
      isolateHandle.ref.send(PingMessage(2, 'test'), null);
      await Future.delayed(Duration(milliseconds: 50));

      manager.stop();
      await isolateHandle.shutdown();
    });
  });

  // ==========================================================================
  // Edge Cases and Error Handling
  // ==========================================================================

  group('Edge Cases', () {
    late LocalRegistry registry;
    late MessageFactory factory;

    setUp(() {
      registry = LocalRegistry();
      factory = TestMessageFactory();
    });

    tearDown(() {
      registry.close();
    });

    test('spawn multiple actors with same name fails', () async {
      final handle1 = await IsolateActor.spawn(
        'actor',
        () => EchoActor('actor'),
        registry,
        factory,
      );

      expect(
        () => IsolateActor.spawn(
          'actor',
          () => EchoActor('actor'),
          registry,
          factory,
        ),
        throwsArgumentError,
      );

      await handle1.shutdown();
    });

    test('registry without global fallback returns null for unknown', () async {
      final localRegistry = LocalRegistry(fallbackToGlobal: false);

      final ref = await localRegistry.lookup('unknown');
      expect(ref, isNull);

      localRegistry.close();
    });

    test('send to closed ref does not crash', () async {
      final receivePort = ReceivePort();
      final ref = IsolateActorRef('actor', receivePort.sendPort);

      ref.close();
      receivePort.close();

      // Should not crash (message goes nowhere)
      ref.send(PingMessage(1, 'test'), null);
    });
  });
}

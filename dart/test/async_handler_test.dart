import 'dart:async';
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

/// Actor with an async handler that delays before replying.
/// Tests that the processing loop awaits async handlers,
/// ensuring sequential message processing (like Java's runLoop).
class AsyncEchoActor extends Actor {
  /// Records the order messages were processed in.
  final List<int> processOrder = [];

  AsyncEchoActor(String name) : super(name);

  @override
  FutureOr<void> receive(Message msg) async {
    if (msg is PingMessage) {
      // Simulate async work (e.g. HTTP call)
      await Future.delayed(Duration(milliseconds: 20));
      processOrder.add(msg.count);
      reply(PongMessage(msg.count + 1, name));
    }
  }
}

/// Actor that replies synchronously.
class SyncEchoActor extends Actor {
  SyncEchoActor(String name) : super(name);

  @override
  FutureOr<void> receive(Message msg) {
    if (msg is PingMessage) {
      reply(PongMessage(msg.count * 2, name));
    }
  }
}

/// Actor that records Start/Shutdown lifecycle messages.
class LifecycleActor extends Actor {
  bool initCalled = false;
  bool shutdownCalled = false;
  final List<String> receivedTypes = [];

  LifecycleActor(String name) : super(name);

  @override
  void init() {
    initCalled = true;
  }

  @override
  void shutdown() {
    shutdownCalled = true;
  }

  @override
  FutureOr<void> receive(Message msg) {
    receivedTypes.add(msg.messageType);
  }
}

void main() {
  group('Async handler + fastSend', () {
    test('async handler completes fastSend future via reply()', () async {
      final manager = Manager();
      final actor = AsyncEchoActor('async_echo');
      final ref = manager.spawn(actor);

      // Start the manager event loop in background
      unawaited(manager.run());

      // fastSend should complete after the async delay
      final reply = await ref.fastSend(PingMessage(10, 'caller'));

      expect(reply, isA<PongMessage>());
      expect((reply as PongMessage).count, equals(11));

      manager.stop();
    });

    test('sync handler completes fastSend future immediately', () async {
      final manager = Manager();
      final actor = SyncEchoActor('sync_echo');
      final ref = manager.spawn(actor);

      unawaited(manager.run());

      final reply = await ref.fastSend(PingMessage(5, 'caller'));

      expect(reply, isA<PongMessage>());
      expect((reply as PongMessage).count, equals(10));

      manager.stop();
    });

    test('concurrent fastSends to async actor all resolve correctly', () async {
      final manager = Manager();
      final actor = AsyncEchoActor('async_concurrent');
      final ref = manager.spawn(actor);

      unawaited(manager.run());

      // Fire 5 fastSends concurrently — the async processing loop must
      // queue them and process one at a time, preserving order.
      final futures = <Future<Message?>>[];
      for (var i = 0; i < 5; i++) {
        futures.add(ref.fastSend(PingMessage(i, 'caller')));
      }

      final replies = await Future.wait(futures);
      for (var i = 0; i < 5; i++) {
        expect(replies[i], isA<PongMessage>());
        expect((replies[i] as PongMessage).count, equals(i + 1));
      }

      // Verify messages were processed in FIFO order
      expect(actor.processOrder, equals([0, 1, 2, 3, 4]));

      manager.stop();
    });

    test('sequential fastSends to async actor all resolve', () async {
      final manager = Manager();
      final actor = AsyncEchoActor('async_seq');
      final ref = manager.spawn(actor);

      unawaited(manager.run());

      for (var i = 0; i < 3; i++) {
        final reply = await ref.fastSend(PingMessage(i, 'caller'));
        expect(reply, isA<PongMessage>());
        expect((reply as PongMessage).count, equals(i + 1));
      }

      manager.stop();
    });
  });

  group('Manager lifecycle', () {
    test('run() calls init and sends StartMessage to all actors', () async {
      final manager = Manager();
      final actor = LifecycleActor('lifecycle');
      manager.spawn(actor);

      unawaited(manager.run());
      await Future.delayed(Duration(milliseconds: 50));

      expect(actor.initCalled, isTrue);
      expect(actor.receivedTypes, contains('StartMessage'));

      manager.stop();
    });

    test('stop() sends ShutdownMessage and calls shutdown()', () async {
      final manager = Manager();
      final actor = LifecycleActor('lifecycle');
      manager.spawn(actor);

      unawaited(manager.run());
      await Future.delayed(Duration(milliseconds: 50));

      manager.stop();
      await Future.delayed(Duration(milliseconds: 50));

      expect(actor.shutdownCalled, isTrue);
    });

    test('isRunning reflects manager state', () async {
      final manager = Manager();
      manager.spawn(LifecycleActor('a'));

      expect(manager.isRunning, isFalse);

      unawaited(manager.run());
      await Future.delayed(Duration(milliseconds: 20));
      expect(manager.isRunning, isTrue);

      manager.stop();
      expect(manager.isRunning, isFalse);
    });
  });

  group('Envelope', () {
    test('isFastSend is true when replyCompleter is set', () {
      final env = Envelope(
        PingMessage(1, 'test'),
        replyCompleter: Completer<Message?>(),
      );
      expect(env.isFastSend, isTrue);
    });

    test('isFastSend is false when no replyCompleter', () {
      final env = Envelope(PingMessage(1, 'test'));
      expect(env.isFastSend, isFalse);
    });

    test('sender is preserved', () {
      final sender = LocalActorRef('sender_ref');
      final env = Envelope(PingMessage(1, 'test'), sender: sender);
      expect(env.sender?.name, equals('sender_ref'));
    });
  });

  group('Actor routing', () {
    test('actor.send routes message through manager', () async {
      final manager = Manager();
      final lifecycle = LifecycleActor('receiver');
      manager.spawn(lifecycle);

      final sender = SyncEchoActor('sender');
      manager.spawn(sender);

      unawaited(manager.run());
      await Future.delayed(Duration(milliseconds: 20));

      // sender sends to receiver via manager
      final receiverRef = manager.getActor('receiver')!;
      sender.send(receiverRef, PingMessage(1, 'sender'));

      await Future.delayed(Duration(milliseconds: 50));

      expect(lifecycle.receivedTypes, contains('PingMessage'));

      manager.stop();
    });
  });
}

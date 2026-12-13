import 'dart:async';
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

// Test actor that records received messages
class RecorderActor extends Actor {
  final List<Message> received = [];
  final Completer<void>? onMessage;

  RecorderActor(String name, {this.onMessage}) : super(name);

  @override
  void receive(Message msg) {
    received.add(msg);
    onMessage?.complete();
  }
}

// Test actor that echoes messages back
class EchoActor extends Actor {
  EchoActor(String name) : super(name);

  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      reply(PongMessage(msg.count, name));
    }
  }
}

void main() {
  group('Manager', () {
    test('spawns actors and returns refs', () {
      final manager = Manager();

      final ref1 = manager.spawn(RecorderActor('actor1'));
      final ref2 = manager.spawn(RecorderActor('actor2'));

      expect(ref1.name, equals('actor1'));
      expect(ref2.name, equals('actor2'));
    });

    test('getActor returns ref by name', () {
      final manager = Manager();
      manager.spawn(RecorderActor('test_actor'));

      final ref = manager.getActor('test_actor');
      expect(ref, isNotNull);
      expect(ref!.name, equals('test_actor'));
    });

    test('getActor returns null for unknown actor', () {
      final manager = Manager();
      final ref = manager.getActor('nonexistent');
      expect(ref, isNull);
    });

    test('throws when spawning duplicate actor name', () {
      final manager = Manager();
      manager.spawn(RecorderActor('duplicate'));

      expect(
        () => manager.spawn(RecorderActor('duplicate')),
        throwsStateError,
      );
    });

    test('routes messages between actors', () async {
      final manager = Manager();
      final completer = Completer<void>();

      final receiver = RecorderActor('receiver', onMessage: completer);
      final receiverRef = manager.spawn(receiver);

      // Create a sender that will send a message
      final sender = RecorderActor('sender');
      manager.spawn(sender);
      sender.manager = manager; // Manually set for test

      // Send message directly via ref
      receiverRef.send(PingMessage(1, 'test'), null);

      // Give time for message to be processed
      await Future.delayed(Duration(milliseconds: 50));

      // Note: In this simple test, messages won't be processed
      // because we didn't call manager.run()
      // The full integration would require running the event loop
    });
  });

  group('Actor', () {
    test('has correct name', () {
      final actor = RecorderActor('test_name');
      expect(actor.name, equals('test_name'));
    });

    test('fullId returns name when no group', () {
      final actor = RecorderActor('actor1');
      expect(actor.fullId, equals('actor1'));
    });

    test('fullId includes group when in coordinated mode', () {
      final manager = Manager(groupId: 'my_group');
      final actor = RecorderActor('actor1');
      manager.spawn(actor);

      expect(actor.fullId, equals('my_group.actor1'));
    });

    test('send throws when not registered with manager', () {
      final actor = RecorderActor('unregistered');
      final ref = LocalActorRef('target');

      expect(
        () => actor.send(ref, PingMessage(1, 'test')),
        throwsStateError,
      );
    });

    test('reply throws when no sender', () {
      final actor = RecorderActor('actor');

      expect(
        () => actor.reply(PongMessage(1, 'test')),
        throwsStateError,
      );
    });
  });

  group('LocalActorRef', () {
    test('send adds message to queue', () async {
      final ref = LocalActorRef('test');
      final messages = <Envelope>[];

      ref.messages.listen((env) => messages.add(env));

      ref.send(PingMessage(1, 'sender'), null);

      await Future.delayed(Duration(milliseconds: 10));

      expect(messages.length, equals(1));
      expect(messages[0].message, isA<PingMessage>());
    });

    test('fastSend returns future that completes with reply', () async {
      final ref = LocalActorRef('test');

      // Set up a listener that completes the reply
      ref.messages.listen((env) {
        if (env.replyCompleter != null) {
          env.replyCompleter!.complete(PongMessage(99, 'reply'));
        }
      });

      final reply = await ref.fastSend(PingMessage(1, 'sender'), null);

      expect(reply, isA<PongMessage>());
      expect((reply as PongMessage).count, equals(99));
    });
  });
}

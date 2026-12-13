import 'dart:convert';
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

const tpIn = '00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01';
const tpChild = '00-4bf92f3577b34da6a3ce929d0e0e4736-b7ad6b7169203331-01';

class Seen {
  final String actor;
  final int sentAtNanos;
  final int sentAtEpochMillis;
  final String? traceparent;
  final int mailboxWaitNanos;
  Seen(this.actor, this.sentAtNanos, this.sentAtEpochMillis, this.traceparent,
      this.mailboxWaitNanos);
}

/// Records envelope metadata for PingMessage and optionally forwards it.
class RecordingActor extends Actor {
  final List<Seen> seen;
  ActorRef? next;
  String? overrideTraceparent;

  RecordingActor(super.name, this.seen);

  @override
  void receive(Message msg) {
    if (msg is! PingMessage) return;
    final env = currentEnvelope!;
    seen.add(Seen(name, env.sentAtNanos, env.sentAtEpochMillis, env.traceparent,
        currentMailboxWaitNanos));
    if (overrideTraceparent != null) {
      setOutgoingTraceparent(overrideTraceparent);
    }
    if (next != null) {
      send(next!, PingMessage(msg.count + 1, name));
    }
  }
}

void main() {
  group('Envelope metadata', () {
    test('local send populates fields and propagates traceparent', () {
      final seen = <Seen>[];
      final manager = Manager();
      final a = RecordingActor('a', seen);
      final b = RecordingActor('b', seen);
      final c = RecordingActor('c', seen);
      final refA = manager.spawn(a);
      final refB = manager.spawn(b);
      final refC = manager.spawn(c);
      a.next = refB; // inherits traceparent
      b.next = refC; // explicit child traceparent
      b.overrideTraceparent = tpChild;

      final beforeNanos = monotonicNanos();
      final beforeMs = DateTime.now().millisecondsSinceEpoch;
      (refA as TraceableActorRef)
          .sendTraced(PingMessage(0, 'test'), null, traceparent: tpIn);
      manager.runUntilEmpty();
      final afterMs = DateTime.now().millisecondsSinceEpoch;

      expect(seen.map((s) => s.actor), equals(['a', 'b', 'c']));
      for (final s in seen) {
        expect(s.sentAtNanos, greaterThanOrEqualTo(beforeNanos));
        expect(s.sentAtEpochMillis, inInclusiveRange(beforeMs, afterMs));
        expect(s.mailboxWaitNanos, greaterThanOrEqualTo(0));
      }
      expect(seen[0].traceparent, equals(tpIn));
      expect(seen[1].traceparent, equals(tpIn));
      expect(seen[2].traceparent, equals(tpChild));
      expect(a.currentEnvelope, isNull);
      expect(a.currentMailboxWaitNanos, equals(-1));
    });

    test('plain send has null traceparent but timestamps set', () {
      final seen = <Seen>[];
      final manager = Manager();
      final ref = manager.spawn(RecordingActor('a', seen));

      ref.send(PingMessage(0, 'test'));
      manager.runUntilEmpty();

      expect(seen, hasLength(1));
      expect(seen.single.traceparent, isNull);
      expect(seen.single.sentAtEpochMillis, greaterThan(0));
    });

    test('LocalActorRef envelopes carry metadata', () async {
      final ref = LocalActorRef('x');
      ref.sendTraced(PingMessage(1, 's'), null,
          traceparent: tpIn, sentAtEpochMillis: 42);
      final env = await ref.messages.first;
      expect(env.traceparent, equals(tpIn));
      expect(env.sentAtEpochMillis, equals(42));
      expect(env.sentAtNanos, greaterThanOrEqualTo(0));
      ref.close();
    });
  });

  group('Wire format metadata', () {
    late JsonSerializer serializer;
    setUp(() => serializer = JsonSerializer(MessageFactory()));

    test('sent_at_ms and traceparent survive JSON round trip', () {
      const sentAtMs = 1765600000123;
      final bytes = serializer.serialize(
        senderActor: 'src',
        senderEndpoint: 'tcp://host:1',
        receiver: 'a',
        message: PingMessage(7, 'src'),
        sentAtEpochMillis: sentAtMs,
        traceparent: tpIn,
      );
      final json = jsonDecode(utf8.decode(bytes)) as Map<String, dynamic>;
      expect(json['sent_at_ms'], equals(sentAtMs));
      expect(json['traceparent'], equals(tpIn));

      final dm = serializer.deserialize(bytes);
      expect(dm.sentAtEpochMillis, equals(sentAtMs));
      expect(dm.traceparent, equals(tpIn));
      expect((dm.message as PingMessage).count, equals(7));

      // Delivered to a Manager actor, the metadata reaches the handler.
      final seen = <Seen>[];
      final manager = Manager();
      final ref = manager.spawn(RecordingActor('a', seen));
      (ref as TraceableActorRef).sendTraced(dm.message, null,
          traceparent: dm.traceparent, sentAtEpochMillis: dm.sentAtEpochMillis);
      manager.runUntilEmpty();
      expect(seen.single.sentAtEpochMillis, equals(sentAtMs));
      expect(seen.single.traceparent, equals(tpIn));
    });

    test('serialize without metadata omits traceparent, includes sent_at_ms',
        () {
      final bytes = serializer.serialize(
        senderActor: 's',
        senderEndpoint: 'tcp://h:1',
        receiver: 'r',
        message: PingMessage(1, 's'),
      );
      final json = jsonDecode(utf8.decode(bytes)) as Map<String, dynamic>;
      expect(json.containsKey('traceparent'), isFalse);
      expect(json['sent_at_ms'], isA<int>());
    });

    test('deserialize tolerates missing metadata (older senders)', () {
      final legacy = {
        'sender_actor': 's',
        'sender_endpoint': 'tcp://h:1',
        'receiver': 'r',
        'message_type': 'PingMessage',
        'message': {'count': 3, 'sender': 's'},
      };
      final dm = serializer.deserialize(utf8.encode(jsonEncode(legacy)));
      expect(dm.sentAtEpochMillis, isNull);
      expect(dm.traceparent, isNull);
      expect((dm.message as PingMessage).count, equals(3));
    });
  });
}

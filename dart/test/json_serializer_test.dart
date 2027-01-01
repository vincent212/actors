import 'dart:convert';
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

void main() {
  late MessageFactory factory;
  late JsonSerializer serializer;

  setUp(() {
    factory = MessageFactory();
    serializer = JsonSerializer(factory);
  });

  group('JsonSerializer', () {
    test('serializes message to correct wire format', () {
      final msg = PingMessage(1, 'dart_ping');

      final bytes = serializer.serialize(
        senderActor: 'dart_ping',
        senderEndpoint: 'tcp://localhost:6000',
        receiver: 'remote_pong',
        message: msg,
      );

      final json = jsonDecode(utf8.decode(bytes)) as Map<String, dynamic>;

      expect(json['sender_actor'], equals('dart_ping'));
      expect(json['sender_endpoint'], equals('tcp://localhost:6000'));
      expect(json['receiver'], equals('remote_pong'));
      expect(json['message_type'], equals('PingMessage'));
      expect(json['message']['count'], equals(1));
      expect(json['message']['sender'], equals('dart_ping'));
    });

    test('deserializes message from wire format', () {
      final envelope = {
        'sender_actor': 'cpp_ping',
        'sender_endpoint': 'tcp://localhost:6001',
        'receiver': 'dart_pong',
        'message_type': 'PingMessage',
        'message': {
          'count': 5,
          'sender': 'cpp_ping',
        },
      };

      final bytes = utf8.encode(jsonEncode(envelope));
      final result = serializer.deserialize(bytes);

      expect(result.senderActor, equals('cpp_ping'));
      expect(result.senderEndpoint, equals('tcp://localhost:6001'));
      expect(result.receiver, equals('dart_pong'));
      expect(result.message, isA<PingMessage>());

      final msg = result.message as PingMessage;
      expect(msg.count, equals(5));
      expect(msg.sender, equals('cpp_ping'));
    });

    test('round-trip serialization preserves data', () {
      final original = PongMessage(42, 'test_actor');

      final bytes = serializer.serialize(
        senderActor: 'sender',
        senderEndpoint: 'tcp://host:1234',
        receiver: 'receiver',
        message: original,
      );

      final result = serializer.deserialize(bytes);
      final restored = result.message as PongMessage;

      expect(restored.count, equals(original.count));
      expect(restored.sender, equals(original.sender));
    });
  });

  group('MessageFactory', () {
    test('creates PingMessage', () {
      final msg = factory.create('PingMessage', {'count': 10, 'sender': 'test'});

      expect(msg, isA<PingMessage>());
      expect((msg as PingMessage).count, equals(10));
    });

    test('creates PongMessage', () {
      final msg = factory.create('PongMessage', {'count': 20, 'sender': 'test'});

      expect(msg, isA<PongMessage>());
      expect((msg as PongMessage).count, equals(20));
    });

    test('creates StartMessage', () {
      final msg = factory.create('StartMessage', {});
      expect(msg, isA<StartMessage>());
    });

    test('creates ShutdownMessage', () {
      final msg = factory.create('ShutdownMessage', {});
      expect(msg, isA<ShutdownMessage>());
    });

    test('throws on unknown message type', () {
      expect(
        () => factory.create('UnknownMessage', {}),
        throwsArgumentError,
      );
    });

    test('can register custom message types', () {
      factory.register(
          'CustomMessage', (data) => PingMessage(data['value'] as int, 'custom'));

      final msg = factory.create('CustomMessage', {'value': 99});
      expect(msg, isA<PingMessage>());
      expect((msg as PingMessage).count, equals(99));
    });
  });
}

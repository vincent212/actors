import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

void main() {
  group('PingMessage', () {
    test('serializes to map correctly', () {
      final msg = PingMessage(42, 'test_sender');

      expect(msg.messageType, equals('PingMessage'));

      final map = msg.toMap();
      expect(map['count'], equals(42));
      expect(map['sender'], equals('test_sender'));
    });

    test('deserializes from map correctly', () {
      final map = {'count': 123, 'sender': 'other_sender'};
      final msg = PingMessage.fromMap(map);

      expect(msg.count, equals(123));
      expect(msg.sender, equals('other_sender'));
    });

    test('handles numeric type conversion', () {
      // JSON deserialization may produce int or double
      final map = {'count': 99.0, 'sender': 'test'};
      final msg = PingMessage.fromMap(map);

      expect(msg.count, equals(99));
    });
  });

  group('PongMessage', () {
    test('serializes to map correctly', () {
      final msg = PongMessage(7, 'pong_sender');

      expect(msg.messageType, equals('PongMessage'));

      final map = msg.toMap();
      expect(map['count'], equals(7));
      expect(map['sender'], equals('pong_sender'));
    });

    test('deserializes from map correctly', () {
      final map = {'count': 88, 'sender': 'pong_actor'};
      final msg = PongMessage.fromMap(map);

      expect(msg.count, equals(88));
      expect(msg.sender, equals('pong_actor'));
    });
  });

  group('StartMessage', () {
    test('has correct message type', () {
      final msg = StartMessage();
      expect(msg.messageType, equals('StartMessage'));
    });

    test('serializes to empty map', () {
      final msg = StartMessage();
      expect(msg.toMap(), isEmpty);
    });
  });

  group('ShutdownMessage', () {
    test('has correct message type', () {
      final msg = ShutdownMessage();
      expect(msg.messageType, equals('ShutdownMessage'));
    });

    test('serializes to empty map', () {
      final msg = ShutdownMessage();
      expect(msg.toMap(), isEmpty);
    });
  });
}

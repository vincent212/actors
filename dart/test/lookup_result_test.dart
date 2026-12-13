import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

void main() {
  group('LookupResult', () {
    test('success creates successful result', () {
      final result = LookupResult.success(
        endpoint: 'tcp://localhost:6000',
        managerId: 'manager1',
      );

      expect(result.found, isTrue);
      expect(result.ambiguous, isFalse);
      expect(result.isSuccess, isTrue);
      expect(result.endpoint, equals('tcp://localhost:6000'));
      expect(result.managerId, equals('manager1'));
      expect(result.error, isNull);
    });

    test('notFound creates not-found result', () {
      final result = LookupResult.notFound();

      expect(result.found, isFalse);
      expect(result.ambiguous, isFalse);
      expect(result.isSuccess, isFalse);
      expect(result.endpoint, isNull);
      expect(result.managerId, isNull);
    });

    test('ambiguousResult creates ambiguous result', () {
      final result = LookupResult.ambiguousResult();

      expect(result.found, isTrue);
      expect(result.ambiguous, isTrue);
      expect(result.isSuccess, isFalse);
    });

    test('withError creates error result', () {
      final result = LookupResult.withError('Connection failed');

      expect(result.found, isFalse);
      expect(result.isSuccess, isFalse);
      expect(result.error, equals('Connection failed'));
    });
  });
}

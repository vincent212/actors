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
// UnifiedRegistry Tests
// ============================================================================

void main() {
  group('UnifiedRegistry Lifecycle', () {
    test('starts and stops correctly', () {
      final registry = UnifiedRegistry();

      expect(registry.isRunning, isFalse);

      registry.start();
      expect(registry.isRunning, isTrue);

      registry.dispose();
      expect(registry.isRunning, isFalse);
    });

    test('start is idempotent', () {
      final registry = UnifiedRegistry();

      registry.start();
      final port1 = registry.lookupPort;

      registry.start(); // Second start should be no-op
      final port2 = registry.lookupPort;

      expect(identical(port1, port2), isTrue);

      registry.dispose();
    });

    test('lookupPort throws if not started', () {
      final registry = UnifiedRegistry();

      expect(
        () => registry.lookupPort,
        throwsA(isA<StateError>()),
      );
    });

    test('dispose clears all actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      // Register some actors
      final port = ReceivePort();
      registry.registerIsolateActor('isolate1', port.sendPort);
      registry.registerSwiftActor('swift1');

      expect(registry.hasActor('isolate1'), isTrue);
      expect(registry.hasActor('swift1'), isTrue);

      registry.dispose();

      // Re-start to check state is cleared
      registry.start();
      expect(registry.hasActor('isolate1'), isFalse);
      expect(registry.hasActor('swift1'), isFalse);

      port.close();
      registry.dispose();
    });
  });

  group('UnifiedRegistry Manager Actors', () {
    test('lookup finds manager actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      final manager = Manager();
      registry.setManager(manager);

      // Spawn actor
      final actor = RecorderActor('managerActor');
      manager.spawn(actor);

      // Lookup
      final ref = registry.lookup('managerActor', senderName: 'test');
      expect(ref, isNotNull);
      expect(ref!.name, equals('managerActor'));

      manager.stop();
      registry.dispose();
    });

    test('hasActor returns true for manager actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      final manager = Manager();
      registry.setManager(manager);

      manager.spawn(RecorderActor('actor1'));

      expect(registry.hasActor('actor1'), isTrue);
      expect(registry.hasActor('nonexistent'), isFalse);

      manager.stop();
      registry.dispose();
    });

    test('getActorType returns manager for manager actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      final manager = Manager();
      registry.setManager(manager);

      manager.spawn(RecorderActor('actor1'));

      expect(registry.getActorType('actor1'), equals('manager'));

      manager.stop();
      registry.dispose();
    });
  });

  group('UnifiedRegistry Isolate Actors', () {
    test('registerIsolateActor adds actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port = ReceivePort();
      registry.registerIsolateActor('isolateActor', port.sendPort);

      expect(registry.hasActor('isolateActor'), isTrue);
      expect(registry.getActorType('isolateActor'), equals('isolate'));

      port.close();
      registry.dispose();
    });

    test('registerIsolateActor throws on duplicate', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port1 = ReceivePort();
      final port2 = ReceivePort();

      registry.registerIsolateActor('actor', port1.sendPort);

      expect(
        () => registry.registerIsolateActor('actor', port2.sendPort),
        throwsA(isA<StateError>()),
      );

      port1.close();
      port2.close();
      registry.dispose();
    });

    test('unregisterIsolateActor removes actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port = ReceivePort();
      registry.registerIsolateActor('actor', port.sendPort);

      expect(registry.hasActor('actor'), isTrue);

      registry.unregisterIsolateActor('actor');

      expect(registry.hasActor('actor'), isFalse);

      port.close();
      registry.dispose();
    });

    test('lookup returns IsolateActorRef for isolate actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port = ReceivePort();
      registry.registerIsolateActor('isolateActor', port.sendPort);

      final ref = registry.lookup('isolateActor', senderName: 'test');
      expect(ref, isNotNull);
      expect(ref, isA<IsolateActorRef>());
      expect(ref!.name, equals('isolateActor'));

      port.close();
      registry.dispose();
    });

    test('lookup caches IsolateActorRef', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port = ReceivePort();
      registry.registerIsolateActor('actor', port.sendPort);

      final ref1 = registry.lookup('actor', senderName: 'test');
      final ref2 = registry.lookup('actor', senderName: 'test');

      expect(identical(ref1, ref2), isTrue);

      port.close();
      registry.dispose();
    });

    test('allActorNames includes isolate actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      final port1 = ReceivePort();
      final port2 = ReceivePort();

      registry.registerIsolateActor('iso1', port1.sendPort);
      registry.registerIsolateActor('iso2', port2.sendPort);

      expect(registry.allActorNames, containsAll(['iso1', 'iso2']));

      port1.close();
      port2.close();
      registry.dispose();
    });
  });

  group('UnifiedRegistry Swift Actors', () {
    test('registerSwiftActor adds actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      registry.registerSwiftActor('swiftActor');

      expect(registry.hasActor('swiftActor'), isTrue);
      expect(registry.getActorType('swiftActor'), equals('swift'));

      registry.dispose();
    });

    test('unregisterSwiftActor removes actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      registry.registerSwiftActor('swiftActor');
      expect(registry.hasActor('swiftActor'), isTrue);

      registry.unregisterSwiftActor('swiftActor');
      expect(registry.hasActor('swiftActor'), isFalse);

      registry.dispose();
    });

    test('lookup returns null for swift actor without factory', () {
      final registry = UnifiedRegistry();
      registry.start();

      registry.registerSwiftActor('swiftActor');

      final ref = registry.lookup('swiftActor', senderName: 'test');
      expect(ref, isNull); // No factory set

      registry.dispose();
    });

    test('lookup uses SwiftActorRefFactory', () {
      final registry = UnifiedRegistry();
      registry.start();

      // Create a mock factory
      String? capturedActorName;
      String? capturedSenderName;
      final mockRef = _MockActorRef('mockSwift');

      registry.setSwiftActorRefFactory((actorName, senderName) {
        capturedActorName = actorName;
        capturedSenderName = senderName;
        return mockRef;
      });

      registry.registerSwiftActor('swiftActor');

      final ref = registry.lookup('swiftActor', senderName: 'testSender');

      expect(ref, same(mockRef));
      expect(capturedActorName, equals('swiftActor'));
      expect(capturedSenderName, equals('testSender'));

      registry.dispose();
    });

    test('allActorNames includes swift actors', () {
      final registry = UnifiedRegistry();
      registry.start();

      registry.registerSwiftActor('swift1');
      registry.registerSwiftActor('swift2');

      expect(registry.allActorNames, containsAll(['swift1', 'swift2']));

      registry.dispose();
    });
  });

  group('UnifiedRegistry Lookup Priority', () {
    test('manager takes priority over isolate with same name', () {
      final registry = UnifiedRegistry();
      registry.start();

      final manager = Manager();
      registry.setManager(manager);

      // Register both types with same name
      final port = ReceivePort();
      registry.registerIsolateActor('actor', port.sendPort);
      manager.spawn(RecorderActor('actor'));

      // Manager should win
      expect(registry.getActorType('actor'), equals('manager'));

      port.close();
      manager.stop();
      registry.dispose();
    });

    test('isolate takes priority over swift with same name', () {
      final registry = UnifiedRegistry();
      registry.start();

      // Register both types with same name
      final port = ReceivePort();
      registry.registerIsolateActor('actor', port.sendPort);
      registry.registerSwiftActor('actor');

      // Isolate should win
      expect(registry.getActorType('actor'), equals('isolate'));

      port.close();
      registry.dispose();
    });
  });

  group('UnifiedRegistry Not Found', () {
    test('lookup returns null for unknown actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      final ref = registry.lookup('nonexistent', senderName: 'test');
      expect(ref, isNull);

      registry.dispose();
    });

    test('hasActor returns false for unknown actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      expect(registry.hasActor('nonexistent'), isFalse);

      registry.dispose();
    });

    test('getActorType returns null for unknown actor', () {
      final registry = UnifiedRegistry();
      registry.start();

      expect(registry.getActorType('nonexistent'), isNull);

      registry.dispose();
    });
  });

  group('RegistryMessages Serialization', () {
    test('RegistryLookupRequest serializes correctly', () {
      final replyPort = ReceivePort();
      final request = RegistryLookupRequest('actorName', replyPort.sendPort);

      final sendable = request.toSendable();
      final restored = RegistryLookupRequest.fromSendable(sendable);

      expect(restored.actorName, equals('actorName'));
      expect(restored.replyPort, isNotNull);

      replyPort.close();
    });

    test('RegistryLookupResponse serializes correctly', () {
      final sendPort = ReceivePort().sendPort;

      final response = RegistryLookupResponse.isolate('actor', sendPort);
      final sendable = response.toSendable();
      final restored = RegistryLookupResponse.fromSendable(sendable);

      expect(restored.actorName, equals('actor'));
      expect(restored.found, isTrue);
      expect(restored.actorType, equals('isolate'));
      expect(restored.sendPort, isNotNull);
    });

    test('RegistryLookupResponse.notFound serializes correctly', () {
      final response = RegistryLookupResponse.notFound('actor');
      final sendable = response.toSendable();
      final restored = RegistryLookupResponse.fromSendable(sendable);

      expect(restored.actorName, equals('actor'));
      expect(restored.found, isFalse);
      expect(restored.actorType, isNull);
      expect(restored.sendPort, isNull);
    });

    test('RegistryForwardRequest serializes correctly', () {
      final senderPort = ReceivePort().sendPort;
      final request = RegistryForwardRequest(
        targetActor: 'target',
        senderActor: 'sender',
        senderPort: senderPort,
        messageType: 'PingMessage',
        messageData: {'count': 42, 'sender': 'test'},
      );

      final sendable = request.toSendable();
      final restored = RegistryForwardRequest.fromSendable(sendable);

      expect(restored.targetActor, equals('target'));
      expect(restored.senderActor, equals('sender'));
      expect(restored.messageType, equals('PingMessage'));
      expect(restored.messageData['count'], equals(42));
    });

    test('RegistryRegisterRequest serializes correctly', () {
      final actorPort = ReceivePort().sendPort;
      final request = RegistryRegisterRequest('myActor', actorPort);

      final sendable = request.toSendable();
      final restored = RegistryRegisterRequest.fromSendable(sendable);

      expect(restored.actorName, equals('myActor'));
      expect(restored.actorPort, isNotNull);
    });
  });

  group('IsolateRegistryProxy', () {
    test('lookup sends request and receives response', () async {
      final registry = UnifiedRegistry();
      registry.start();

      // Register an isolate actor
      final actorPort = ReceivePort();
      registry.registerIsolateActor('targetActor', actorPort.sendPort);

      // Create proxy
      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      // Lookup
      final response = await proxy.lookup('targetActor');

      expect(response, isNotNull);
      expect(response!.found, isTrue);
      expect(response.actorType, equals('isolate'));
      expect(response.sendPort, isNotNull);

      actorPort.close();
      selfPort.close();
      registry.dispose();
    });

    test('lookup returns null for unknown actor', () async {
      final registry = UnifiedRegistry();
      registry.start();

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      final response = await proxy.lookup('nonexistent');
      expect(response, isNull);

      selfPort.close();
      registry.dispose();
    });

    test('getCachedPort returns cached SendPort after lookup', () async {
      final registry = UnifiedRegistry();
      registry.start();

      final actorPort = ReceivePort();
      registry.registerIsolateActor('actor', actorPort.sendPort);

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      // Before lookup - no cache
      expect(proxy.getCachedPort('actor'), isNull);

      // After lookup - cached
      await proxy.lookup('actor');
      expect(proxy.getCachedPort('actor'), isNotNull);

      actorPort.close();
      selfPort.close();
      registry.dispose();
    });

    test('invalidateCache clears specific actor', () async {
      final registry = UnifiedRegistry();
      registry.start();

      final actorPort = ReceivePort();
      registry.registerIsolateActor('actor', actorPort.sendPort);

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      await proxy.lookup('actor');
      expect(proxy.getCachedPort('actor'), isNotNull);

      proxy.invalidateCache('actor');
      expect(proxy.getCachedPort('actor'), isNull);

      actorPort.close();
      selfPort.close();
      registry.dispose();
    });

    test('clearCache clears all cached ports', () async {
      final registry = UnifiedRegistry();
      registry.start();

      final port1 = ReceivePort();
      final port2 = ReceivePort();
      registry.registerIsolateActor('actor1', port1.sendPort);
      registry.registerIsolateActor('actor2', port2.sendPort);

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      await proxy.lookup('actor1');
      await proxy.lookup('actor2');

      proxy.clearCache();

      expect(proxy.getCachedPort('actor1'), isNull);
      expect(proxy.getCachedPort('actor2'), isNull);

      port1.close();
      port2.close();
      selfPort.close();
      registry.dispose();
    });

    test('sendDirect sends message via SendPort', () async {
      final registry = UnifiedRegistry();
      registry.start();

      final targetPort = ReceivePort();
      final completer = Completer<IsolateEnvelope>();

      targetPort.listen((data) {
        if (data is List) {
          completer.complete(IsolateEnvelope.fromSendable(data));
        }
      });

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      proxy.sendDirect(targetPort.sendPort, PingMessage(42, 'sender'), 'senderName');

      final envelope = await completer.future.timeout(Duration(seconds: 1));
      expect(envelope.messageType, equals('PingMessage'));
      expect(envelope.senderName, equals('senderName'));

      targetPort.close();
      selfPort.close();
      registry.dispose();
    });

    test('sendMessage forwards through registry', () async {
      final registry = UnifiedRegistry(
        messageFactory: (type, data) {
          if (type == 'PingMessage' || type == 'Ping') {
            return PingMessage.fromMap(data);
          }
          return null;
        },
      );
      registry.start();

      final manager = Manager();
      registry.setManager(manager);

      final actor = RecorderActor('targetActor');
      manager.spawn(actor);

      // Process Start message
      manager.runOnce();

      final selfPort = ReceivePort();
      final proxy = IsolateRegistryProxy(registry.lookupPort, selfPort.sendPort);

      proxy.sendMessage(
        target: 'targetActor',
        sender: 'senderActor',
        message: PingMessage(99, 'test'),
      );

      // Give time for message to be forwarded through registry
      await Future.delayed(Duration(milliseconds: 100));
      manager.runOnce(); // Process the forwarded message

      // Actor should have received: Start + Ping
      expect(actor.received.length, equals(2));
      expect(actor.received[0], isA<StartMessage>());
      expect(actor.received[1], isA<PingMessage>());

      selfPort.close();
      manager.stop();
      registry.dispose();
    });
  });

  group('IsolateActor with UnifiedRegistry', () {
    late UnifiedRegistry registry;
    late MessageFactory factory;

    setUp(() {
      registry = UnifiedRegistry();
      registry.start();
      factory = TestMessageFactory();
    });

    tearDown(() {
      registry.dispose();
    });

    test('spawn registers actor with registry', () async {
      final handle = await IsolateActor.spawn(
        'testActor',
        () => EchoActor('testActor'),
        registry,
        factory,
      );

      expect(registry.hasActor('testActor'), isTrue);
      expect(registry.getActorType('testActor'), equals('isolate'));

      await handle.shutdown();
    });

    test('shutdown unregisters actor from registry', () async {
      final handle = await IsolateActor.spawn(
        'testActor',
        () => EchoActor('testActor'),
        registry,
        factory,
      );

      expect(registry.hasActor('testActor'), isTrue);

      await handle.shutdown();

      expect(registry.hasActor('testActor'), isFalse);
    });

    test('lookup returns IsolateActorRef for spawned actor', () async {
      final handle = await IsolateActor.spawn(
        'testActor',
        () => EchoActor('testActor'),
        registry,
        factory,
      );

      final ref = registry.lookup('testActor', senderName: 'main');
      expect(ref, isNotNull);
      expect(ref, isA<IsolateActorRef>());

      await handle.shutdown();
    });

    test('multiple isolate actors registered correctly', () async {
      final handles = await Future.wait([
        IsolateActor.spawn('actor1', () => EchoActor('actor1'), registry, factory),
        IsolateActor.spawn('actor2', () => EchoActor('actor2'), registry, factory),
        IsolateActor.spawn('actor3', () => EchoActor('actor3'), registry, factory),
      ]);

      expect(registry.allActorNames, containsAll(['actor1', 'actor2', 'actor3']));

      for (final handle in handles) {
        await handle.shutdown();
      }
    });

    test('duplicate spawn throws StateError', () async {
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
        throwsA(isA<StateError>()),
      );

      await handle1.shutdown();
    });
  });

  group('Cross-Isolate Communication', () {
    late UnifiedRegistry registry;
    late MessageFactory factory;

    setUp(() {
      registry = UnifiedRegistry();
      registry.start();
      factory = TestMessageFactory();
    });

    tearDown(() {
      registry.dispose();
    });

    test('isolate actors can lookup each other', () async {
      final handle1 = await IsolateActor.spawn(
        'actor1',
        () => EchoActor('actor1'),
        registry,
        factory,
      );

      final handle2 = await IsolateActor.spawn(
        'actor2',
        () => EchoActor('actor2'),
        registry,
        factory,
      );

      // actor1's ref can be looked up and used
      final ref1 = registry.lookup('actor1', senderName: 'test');
      expect(ref1, isNotNull);

      // actor2's ref can be looked up and used
      final ref2 = registry.lookup('actor2', senderName: 'test');
      expect(ref2, isNotNull);

      await handle1.shutdown();
      await handle2.shutdown();
    });

    test('manager and isolate actors coexist', () async {
      final manager = Manager();
      registry.setManager(manager);

      // Spawn manager actor
      final managerActor = RecorderActor('managerActor');
      manager.spawn(managerActor);

      // Spawn isolate actor
      final handle = await IsolateActor.spawn(
        'isolateActor',
        () => EchoActor('isolateActor'),
        registry,
        factory,
      );

      // Both should be findable
      expect(registry.hasActor('managerActor'), isTrue);
      expect(registry.hasActor('isolateActor'), isTrue);

      expect(registry.getActorType('managerActor'), equals('manager'));
      expect(registry.getActorType('isolateActor'), equals('isolate'));

      await handle.shutdown();
      manager.stop();
    });
  });
}

// ============================================================================
// Mock Classes
// ============================================================================

class _MockActorRef implements ActorRef {
  @override
  final String name;

  _MockActorRef(this.name);

  @override
  void send(Message msg, [ActorRef? sender]) {}

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) async => null;
}

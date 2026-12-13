# Dart Actors Developer Guide

This document provides a comprehensive guide to the Dart implementation of the M2 actor framework.

## Table of Contents

1. [Architecture Overview](#architecture-overview)
2. [Core Concepts](#core-concepts)
3. [Creating Actors](#creating-actors)
4. [Message Handling](#message-handling)
5. [Manager and Lifecycle](#manager-and-lifecycle)
6. [Isolate Actors](#isolate-actors)
7. [Remote Communication](#remote-communication)
8. [GlobalRegistry Integration](#globalregistry-integration)
9. [Flutter Integration](#flutter-integration)
10. [Testing](#testing)

---

## Architecture Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                        GlobalRegistry                            │
│                    (Actor Discovery + Heartbeat)                 │
└─────────────────────────────────────────────────────────────────┘
        ▲                       ▲                       ▲
        │ ZMQ                   │ ZMQ                   │ ZMQ
        │                       │                       │
┌───────┴───────┐       ┌───────┴───────┐       ┌───────┴───────┐
│  Dart Actor   │◄─────►│  C++/Java     │◄─────►│ Python/Rust   │
│  (m2_actors)  │  ZMQ  │    Actor      │  ZMQ  │    Actor      │
└───────────────┘  JSON └───────────────┘  JSON └───────────────┘
```

---

## Core Concepts

### Actor

Actors are the fundamental unit of computation. Each actor:
- Has a unique name within its manager
- Processes messages one at a time (sequentially)
- Can send messages to other actors
- Maintains isolated state

### Message

Messages carry data between actors. They must implement:
- `messageType` - String identifier for the wire format
- `toMap()` - Serialization to Map
- `fromMap()` - Static deserialization method

### ActorRef

ActorRef is a handle for sending messages to an actor without direct access to the actor instance.

### Manager

The Manager handles actor lifecycle, message routing, and the event loop.

---

## Creating Actors

### Step 1: Define Messages

```dart
class OrderMessage extends Message {
  final String orderId;
  final double price;
  final int quantity;

  OrderMessage(this.orderId, this.price, this.quantity);

  @override
  String get messageType => 'OrderMessage';

  @override
  Map<String, dynamic> toMap() => {
    'order_id': orderId,
    'price': price,
    'quantity': quantity,
  };

  static OrderMessage fromMap(Map<String, dynamic> data) {
    return OrderMessage(
      data['order_id'] as String,
      (data['price'] as num).toDouble(),
      (data['quantity'] as num).toInt(),
    );
  }
}
```

### Step 2: Create Actor Class

```dart
part 'order_processor.g.dart';

@ActorHandlers()
class OrderProcessor extends Actor with _$OrderProcessorHandlers {
  final List<String> processedOrders = [];

  OrderProcessor() : super('order_processor');

  @override
  void init() {
    print('OrderProcessor starting...');
  }

  @override
  void shutdown() {
    print('OrderProcessor shutting down. Processed ${processedOrders.length} orders.');
  }

  @Handler()
  void onOrderMessage(OrderMessage msg) {
    print('Processing order ${msg.orderId}: ${msg.quantity}@${msg.price}');
    processedOrders.add(msg.orderId);

    // Reply with confirmation
    reply(OrderConfirmation(msg.orderId, true));
  }

  @Handler()
  void onCancelOrder(CancelOrderMessage msg) {
    print('Cancelling order ${msg.orderId}');
    processedOrders.remove(msg.orderId);
  }
}
```

### Step 3: Generate Handler Code

```bash
dart run build_runner build
```

This generates `order_processor.g.dart`:

```dart
mixin _$OrderProcessorHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is OrderMessage) {
      (this as OrderProcessor).onOrderMessage(msg);
      return;
    }
    if (msg is CancelOrderMessage) {
      (this as OrderProcessor).onCancelOrder(msg);
      return;
    }
  }
}
```

---

## Message Handling

### Handler Methods

Handler methods are annotated with `@Handler()` and must:
- Take exactly one parameter (a Message subclass)
- Be named descriptively (e.g., `onOrderMessage`)

### Sending Messages

```dart
// Send to another actor
send(targetRef, OrderMessage('ORD-001', 99.50, 100));

// Reply to current sender
reply(OrderConfirmation('ORD-001', true));
```

### Accessing Sender

```dart
@Handler()
void onPingMessage(PingMessage msg) {
  // senderRef is automatically set to the message sender
  print('Received ping from ${senderRef?.name}');
  reply(PongMessage(msg.count, name));
}
```

---

## Manager and Lifecycle

### Creating a Manager

```dart
// Simple manager
final manager = Manager();

// With ZMQ endpoint for remote communication
final manager = Manager(endpoint: 'tcp://*:6000');

// With group ID for coordinated mode
final manager = Manager(endpoint: 'tcp://*:6000', groupId: 'my_group');
```

### Spawning Actors

```dart
final orderRef = manager.spawn(OrderProcessor());
final loggerRef = manager.spawn(LoggerActor());
```

### Running the Event Loop

```dart
// Run until manager.stop() is called
await manager.run();
```

### Stopping the Manager

```dart
// From inside an actor
manager?.stop();

// From outside
manager.stop();
```

---

## Isolate Actors

Dart isolates don't share memory, unlike threads in C++/Java/Rust. For true parallelism and CPU-bound work, use IsolateActor.

### Why Isolate Actors?

| Feature | Manager | IsolateActor |
|---------|---------|--------------|
| Concurrency | Single isolate, shared queue | One isolate per actor |
| Parallelism | None (sequential) | True parallel execution |
| Determinism | FIFO, deterministic | Non-deterministic |
| Use case | Simulation, testing, I/O-bound | Production, CPU-bound work |
| Registry needed | No | Yes (LocalRegistry) |
| Message serialization | Not required | Required |

### Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│ Dart Process                                                    │
│                                                                 │
│  ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│  │ Isolate A   │    │ Isolate B   │    │ Isolate C   │         │
│  │  ActorA     │    │  ActorB     │    │  ActorC     │         │
│  └──────┬──────┘    └──────┬──────┘    └──────┬──────┘         │
│         │                  │                  │                 │
│         └──────────────────┼──────────────────┘                 │
│                            ▼                                    │
│                   ┌────────────────┐                            │
│                   │ Local Registry │  ← SendPort exchange       │
│                   └───────┬────────┘                            │
│                           │ lookupGlobal?                       │
└───────────────────────────┼─────────────────────────────────────┘
                            ▼
                   ┌────────────────┐
                   │ Global Registry│  ← ZMQ cross-process
                   └────────────────┘
```

### Two-Level Registry (Dart-Specific)

Unlike C++/Java/Rust where threads share memory, Dart isolates are completely isolated. The **LocalRegistry** enables SendPort exchange between isolates within the same process. For cross-process lookup, use **GlobalRegistry**.

| Language | Thread Model | Shared Memory? | Local Registry? |
|----------|--------------|----------------|-----------------|
| C++      | OS threads   | Yes            | No - HashMap    |
| Java     | Virtual threads | Yes         | No - ConcurrentHashMap |
| Rust     | OS threads   | Yes (Arc)      | No - DashMap    |
| **Dart** | **Isolates** | **No**         | **Yes - LocalRegistry** |

### Creating Isolate Actors

```dart
// 1. Create LocalRegistry
final registry = LocalRegistry();

// 2. Create MessageFactory for deserialization
final factory = MessageFactory();
factory.register('MyMessage', MyMessage.fromMap);

// 3. Spawn actor in isolate
final handle = await IsolateActor.spawn(
  'myActor',
  () => MyActor('myActor'),  // Factory function (must be top-level or static)
  registry,
  factory,
);

// 4. Send messages via the handle's ref
handle.ref.send(MyMessage('hello'), null);

// 5. Shutdown when done
await handle.shutdown();
```

### Looking Up Actors

```dart
// Local lookup (same Dart process)
final localRef = await registry.lookup('otherActor');
if (localRef != null) {
  localRef.send(PingMessage(1, 'sender'), null);
}

// Global lookup (cross-process)
final result = await registry.lookupGlobal('remoteActor');
if (result.found) {
  // Construct RemoteActorRef with result.endpoint
  print('Found at ${result.endpoint}');
}
```

### Multiple Parallel Actors

```dart
// Spawn multiple actors in parallel
final handles = await Future.wait([
  IsolateActor.spawn('worker1', () => WorkerActor('worker1'), registry, factory),
  IsolateActor.spawn('worker2', () => WorkerActor('worker2'), registry, factory),
  IsolateActor.spawn('worker3', () => WorkerActor('worker3'), registry, factory),
]);

// Send work to all (runs in parallel)
for (final handle in handles) {
  handle.ref.send(WorkMessage(heavyComputation), null);
}

// Shutdown all
for (final handle in handles) {
  await handle.shutdown();
}
```

### Mixing Manager and Isolate Actors

```dart
// Manager for lightweight, sequential actors
final manager = Manager();
final sequentialRef = manager.spawn(SequentialActor());

// IsolateActor for CPU-bound work
final registry = LocalRegistry();
final cpuBoundHandle = await IsolateActor.spawn(
  'cpuBound',
  () => CpuBoundActor(),
  registry,
  factory,
);

// Both can coexist
sequentialRef.send(LightMessage(), null);
cpuBoundHandle.ref.send(HeavyMessage(), null);
```

### Important Notes

1. **Actor factory must be top-level or static** - Dart isolates can't capture closures with non-sendable objects.

2. **Messages must be serializable** - Isolates don't share memory, so messages are serialized.

3. **LocalRegistry is Dart-specific** - Other languages (C++, Java, Rust) don't need this because their threads share memory.

---

## Remote Communication

### Setting Up Remote Communication

```dart
// Create ZMQ sender
final zmqSender = ZmqSender();
zmqSender.init();

// Create serializer with message factory
final factory = MessageFactory();
factory.register('OrderMessage', OrderMessage.fromMap);
final serializer = JsonSerializer(factory);

// Create remote actor reference
final remoteRef = RemoteActorRef(
  name: 'remote_processor',
  endpoint: 'tcp://remote-host:6001',
  sender: zmqSender,
  serializer: serializer,
  localEndpoint: 'tcp://localhost:6000',
  localActorName: 'local_sender',
);

// Send message to remote actor
send(remoteRef, OrderMessage('ORD-001', 99.50, 100));
```

### Receiving Remote Messages

```dart
final receiver = ZmqReceiver(
  endpoint: 'tcp://*:6000',
  manager: manager,
  serializer: serializer,
);
await receiver.start();
```

---

## GlobalRegistry Integration

### Connecting to Registry

```dart
final registry = GlobalRegistryClient('tcp://localhost:5556');
registry.connect();
```

### Registering Actors

```dart
await registry.registerManager(
  managerId: 'dart_manager',
  managerEndpoint: 'tcp://localhost:6000',
  actorNames: ['order_processor', 'logger'],
);
```

### Looking Up Actors

```dart
final result = await registry.lookupActor('remote_processor');

if (result.isSuccess) {
  print('Found at ${result.endpoint}');

  final remoteRef = RemoteActorRef(
    name: 'remote_processor',
    endpoint: result.endpoint!,
    // ... other params
  );
}
```

---

## Flutter Integration

### Package Setup

```yaml
# pubspec.yaml
dependencies:
  m2_actors:
    path: path/to/actors/dart

dev_dependencies:
  build_runner: ^2.4.0
```

### Running Code Generation

```bash
flutter pub run build_runner build
```

### Using in Flutter Widget

```dart
class TradingWidget extends StatefulWidget {
  @override
  _TradingWidgetState createState() => _TradingWidgetState();
}

class _TradingWidgetState extends State<TradingWidget> {
  late Manager _manager;
  late ActorRef _traderRef;

  @override
  void initState() {
    super.initState();
    _manager = Manager();
    _traderRef = _manager.spawn(TraderActor());
    _manager.run(); // Runs in background
  }

  @override
  void dispose() {
    _manager.stop();
    super.dispose();
  }

  void _placeOrder() {
    _traderRef.send(OrderMessage('ORD-001', 99.50, 100), null);
  }

  @override
  Widget build(BuildContext context) {
    return ElevatedButton(
      onPressed: _placeOrder,
      child: Text('Place Order'),
    );
  }
}
```

---

## Testing

### Unit Testing Actors

```dart
import 'package:test/test.dart';
import 'package:m2_actors/m2_actors.dart';

void main() {
  test('OrderProcessor processes orders', () async {
    final manager = Manager();
    final processor = OrderProcessor();
    final ref = manager.spawn(processor);

    ref.send(OrderMessage('ORD-001', 99.50, 100), null);

    await Future.delayed(Duration(milliseconds: 50));

    expect(processor.processedOrders, contains('ORD-001'));
  });
}
```

### Testing Serialization

```dart
test('OrderMessage round-trip', () {
  final factory = MessageFactory();
  factory.register('OrderMessage', OrderMessage.fromMap);
  final serializer = JsonSerializer(factory);

  final original = OrderMessage('ORD-001', 99.50, 100);

  final bytes = serializer.serialize(
    senderActor: 'test',
    senderEndpoint: 'tcp://localhost:6000',
    receiver: 'target',
    message: original,
  );

  final result = serializer.deserialize(bytes);
  final restored = result.message as OrderMessage;

  expect(restored.orderId, equals('ORD-001'));
  expect(restored.price, equals(99.50));
  expect(restored.quantity, equals(100));
});
```

---

## Comparison with Other Languages

| Feature | Dart | Java | Python | Rust |
|---------|------|------|--------|------|
| Handler registration | Code generation | Reflection | Decorator | Macro |
| ZeroMQ library | dart:ffi | JeroMQ | pyzmq | zmq crate |
| JSON library | dart:convert | Jackson | json | serde_json |
| Async model | async/await | CompletableFuture | asyncio | async/await |
| Memory management | GC | GC | GC | Ownership |

---

## Troubleshooting

### Handler Not Called

- Ensure method is annotated with `@Handler()`
- Ensure class is annotated with `@ActorHandlers()`
- Run `dart run build_runner build` after changes
- Check that message type matches exactly

### Message Not Delivered

- Verify message type is registered with MessageFactory
- Check that endpoints match (sender connects to receiver's bind)
- Ensure receiver is running before sender connects

### Build Runner Issues

```bash
# Clean and rebuild
dart run build_runner clean
dart run build_runner build --delete-conflicting-outputs
```

---

## See Also

- [README.md](README.md) - Quick start guide
- [CROSS_LANGUAGE_EXAMPLE.md](../../docs/CROSS_LANGUAGE_EXAMPLE.md) - Cross-language examples
- [GLOBAL_REGISTRY.md](../../docs/GLOBAL_REGISTRY.md) - Actor discovery service
- [COORDINATOR.md](../../docs/COORDINATOR.md) - GroupManager protocol

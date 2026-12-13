# Remote Actors Guide - Dart

This guide explains how to use Dart actors across multiple processes via ZeroMQ.

## Overview

Remote communication uses:
- **ZmqSender** - Sends messages to remote processes
- **ZmqReceiver** - Receives messages and routes to local actors
- **RemoteActorRef** - ActorRef that sends via ZMQ instead of local queue
- **JsonSerializer** - Serializes/deserializes messages to JSON wire format
- **MessageFactory** - Registry for message type deserialization

## Architecture

```
Process A (port 6000)                    Process B (port 6001)
┌─────────────────────┐                  ┌─────────────────────┐
│  ┌───────────────┐  │                  │  ┌───────────────┐  │
│  │  ZmqReceiver  │◄─┼──── ZMQ ────────┼──│   ZmqSender   │  │
│  └───────────────┘  │                  │  └───────────────┘  │
│  ┌───────────────┐  │                  │  ┌───────────────┐  │
│  │   ZmqSender   │──┼──── ZMQ ────────┼─►│  ZmqReceiver  │  │
│  └───────────────┘  │                  │  └───────────────┘  │
│  ┌───────────────┐  │                  │  ┌───────────────┐  │
│  │   PongActor   │  │                  │  │   PingActor   │  │
│  └───────────────┘  │                  │  └───────────────┘  │
└─────────────────────┘                  └─────────────────────┘
```

## Wire Format

Messages are serialized as JSON (compatible with C++, Java, Python, Rust):

```json
{
  "sender_actor": "dart_ping",
  "sender_endpoint": "tcp://localhost:6001",
  "receiver": "pong",
  "message_type": "PingMessage",
  "message": {
    "count": 1,
    "sender": "dart_ping"
  }
}
```

- `sender_actor` - Name of sending actor
- `sender_endpoint` - ZMQ endpoint for replies
- `receiver` - Name of target actor
- `message_type` - Class name for deserialization
- `message` - The message data (Map)

### Envelope metadata (optional keys)

The Dart serializer also writes `sent_at_ms` (sender wall clock, ms since epoch) and, when set, `traceparent` (W3C Trace Context):

```json
{
  "sender_actor": "dart_ping",
  "sender_endpoint": "tcp://localhost:6001",
  "receiver": "pong",
  "message_type": "PingMessage",
  "message": {"count": 1, "sender": "dart_ping"},
  "sent_at_ms": 1765600000123,
  "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
}
```

- `JsonSerializer.serialize(..., sentAtEpochMillis:, traceparent:)` - both optional; `sent_at_ms` defaults to now, `traceparent` is omitted when null.
- `DeserializedMessage.sentAtEpochMillis` / `.traceparent` are null when the sender did not include them (older senders, C++/Rust/Python).
- `RemoteActorRef.sendTraced(msg, sender, traceparent: tp)` sends with a traceparent; `Actor.send` to a remote ref propagates the handler's `outgoingTraceparent` automatically.
- A handler reads the values with `currentEnvelope` (see `CLAUDE_AGENT_GUIDE.md`, "Envelope metadata").

---

## Defining Messages

Messages must implement `Message` and provide serialization methods:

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

### Requirements

1. **`messageType` must match across languages** - Case-sensitive, exact match
2. **Field names must match** - JSON keys must be identical
3. **Handle numeric type conversion** - JSON may produce `int` or `double`
4. **Use JSON-serializable types** - `int`, `double`, `String`, `bool`, `List`, `Map`

---

## Message Registration

Register messages with the `MessageFactory` for deserialization:

```dart
final factory = MessageFactory();

// Register custom messages
factory.register('OrderMessage', OrderMessage.fromMap);
factory.register('FillMessage', FillMessage.fromMap);
factory.register('CancelMessage', CancelMessage.fromMap);
```

### Built-in Messages

These are pre-registered:
- `PingMessage`
- `PongMessage`
- `StartMessage`
- `ShutdownMessage`

---

## Setting Up Remote Communication

### Step 1: Create MessageFactory and JsonSerializer

```dart
final factory = MessageFactory();
factory.register('OrderMessage', OrderMessage.fromMap);

final serializer = JsonSerializer(factory);
```

### Step 2: Create ZmqSender

```dart
final zmqSender = ZmqSender();
zmqSender.init();
```

### Step 3: Create Manager and Actors

```dart
final manager = Manager(endpoint: 'tcp://*:6000');

final processor = OrderProcessor();
manager.spawn(processor);
```

### Step 4: Create ZmqReceiver

```dart
final receiver = ZmqReceiver(
  endpoint: 'tcp://*:6000',
  manager: manager,
  serializer: serializer,
);
await receiver.start();
```

### Step 5: Create RemoteActorRef

```dart
final remoteRef = RemoteActorRef(
  name: 'remote_processor',
  endpoint: 'tcp://remote-host:6001',
  sender: zmqSender,
  serializer: serializer,
  localEndpoint: 'tcp://localhost:6000',
  localActorName: 'my_actor',
);
```

### Step 6: Send Messages

```dart
// Works the same as local actors
send(remoteRef, OrderMessage('ORD-001', 99.50, 100));
```

---

## Complete Example: Two Processes

### Process A: Pong (port 6000)

```dart
// pong_process.dart
import 'package:m2_actors/m2_actors.dart';

part 'pong_process.g.dart';

@ActorHandlers()
class PongActor extends Actor with _$PongActorHandlers {
  PongActor() : super('pong');

  @Handler()
  void onPingMessage(PingMessage msg) {
    print('[pong] Received ping #${msg.count} from ${msg.sender}');
    reply(PongMessage(msg.count, name));
  }
}

void main() async {
  const endpoint = 'tcp://*:6000';

  // Setup
  final factory = MessageFactory();
  final serializer = JsonSerializer(factory);
  final zmqSender = ZmqSender();
  zmqSender.init();

  // Create manager and actor
  final manager = Manager(endpoint: endpoint);
  manager.spawn(PongActor());

  // Setup receiver
  final receiver = ZmqReceiver(
    endpoint: endpoint,
    manager: manager,
    serializer: serializer,
  );
  await receiver.start();

  print('Pong process ready on $endpoint');
  await manager.run();

  // Cleanup
  receiver.stop();
  zmqSender.close();
}
```

### Process B: Ping (port 6001)

```dart
// ping_process.dart
import 'package:m2_actors/m2_actors.dart';

part 'ping_process.g.dart';

@ActorHandlers()
class PingActor extends Actor with _$PingActorHandlers {
  final ActorRef pongRef;
  final int maxPings;
  int _count = 0;

  PingActor(this.pongRef, this.maxPings) : super('ping');

  @override
  void init() {
    print('[ping] Starting, sending first ping');
    send(pongRef, PingMessage(1, name));
    _count = 1;
  }

  @Handler()
  void onPongMessage(PongMessage msg) {
    print('[ping] Received pong #${msg.count}');

    if (_count < maxPings) {
      _count++;
      send(pongRef, PingMessage(_count, name));
    } else {
      print('[ping] Done!');
      manager?.stop();
    }
  }
}

void main() async {
  const localEndpoint = 'tcp://*:6001';
  const remoteEndpoint = 'tcp://localhost:6000';

  // Setup
  final factory = MessageFactory();
  final serializer = JsonSerializer(factory);
  final zmqSender = ZmqSender();
  zmqSender.init();

  // Create remote reference
  final remotePong = RemoteActorRef(
    name: 'pong',
    endpoint: remoteEndpoint,
    sender: zmqSender,
    serializer: serializer,
    localEndpoint: 'tcp://localhost:6001',
    localActorName: 'ping',
  );

  // Create manager and actor
  final manager = Manager(endpoint: localEndpoint);
  manager.spawn(PingActor(remotePong, 5));

  // Setup receiver for replies
  final receiver = ZmqReceiver(
    endpoint: localEndpoint,
    manager: manager,
    serializer: serializer,
  );
  await receiver.start();

  print('Ping process starting...');
  await manager.run();

  // Cleanup
  receiver.stop();
  zmqSender.close();
}
```

### Running

```bash
# Terminal 1 - Start pong
dart run pong_process.dart

# Terminal 2 - Start ping
dart run ping_process.dart
```

Expected output:
```
# Terminal 1 (pong):
Pong process ready on tcp://*:6000
[pong] Received ping #1 from ping
[pong] Received ping #2 from ping
[pong] Received ping #3 from ping
[pong] Received ping #4 from ping
[pong] Received ping #5 from ping

# Terminal 2 (ping):
Ping process starting...
[ping] Starting, sending first ping
[ping] Received pong #1
[ping] Received pong #2
[ping] Received pong #3
[ping] Received pong #4
[ping] Received pong #5
[ping] Done!
```

---

## Cross-Language Communication

Dart actors can communicate with C++, Java, Python, and Rust actors.

### Message Name Matching (Critical)

The `message_type` field must match **exactly** between languages:

| Dart | Python | Java | Rust | C++ |
|------|--------|------|------|-----|
| `'PingMessage'` | `@register_message class PingMessage` | `"PingMessage"` | `register_remote_message::<PingMessage>("PingMessage")` | `"PingMessage"` |

### Field Names Must Match

```dart
// Dart
class PingMessage extends Message {
  final int count;    // Field: "count"
  final String sender; // Field: "sender"
  // ...
}
```

```python
# Python
@register_message
class PingMessage:
    def __init__(self, count: int, sender: str):
        self.count = count    # Field: "count" - must match!
        self.sender = sender  # Field: "sender" - must match!
```

```java
// Java
public class PingMessage extends Message {
    private final int count;    // Field: "count"
    private final String sender; // Field: "sender"
    // ...
}
```

### Running Dart with Other Languages

**Dart Ping + Python Pong:**
```bash
# Terminal 1 - Python pong
cd actors/python/examples
python3 pong_process.py

# Terminal 2 - Dart ping
cd actors/dart
dart run example/cross_language_ping_pong.dart --target tcp://localhost:5001
```

**Dart Ping + C++ Pong:**
```bash
# Terminal 1 - C++ pong
./cpp_ponger --bind tcp://*:6001

# Terminal 2 - Dart ping
cd actors/dart
dart run example/cross_language_ping_pong.dart --target tcp://localhost:6001
```

**Dart Pong + Any Language Ping:**
```bash
# Terminal 1 - Dart pong
cd actors/dart
dart run example/cross_language_ping_pong.dart --mode ponger --bind tcp://*:6000

# Terminal 2 - Python/Java/Rust/C++ ping targeting tcp://localhost:6000
```

---

## GlobalRegistry Integration

Use GlobalRegistry for actor discovery across processes:

```dart
final registry = GlobalRegistryClient('tcp://localhost:5556');
registry.connect();

// Register this manager
await registry.registerManager(
  managerId: 'dart_manager',
  managerEndpoint: 'tcp://localhost:6000',
  actorNames: ['my_actor'],
);

// Look up remote actor
final result = await registry.lookupActor('remote_actor');
if (result.isSuccess) {
  final remoteRef = RemoteActorRef(
    name: 'remote_actor',
    endpoint: result.endpoint!,
    // ...
  );
}
```

### With GlobalRegistry

```bash
# Terminal 1 - Start GlobalRegistry
./global_registry --port 5556

# Terminal 2 - Start C++ pong
./cpp_ponger --registry tcp://localhost:5556

# Terminal 3 - Start Dart ping
dart run example/cross_language_ping_pong.dart \
  --registry tcp://localhost:5556 --target-actor cpp_pong
```

---

## Reply Routing

When ZmqReceiver receives a message, it creates a RemoteActorRef for the sender automatically:

```dart
// ZmqReceiver does this internally:
final senderRef = RemoteActorRef(
  name: deserializedMessage.senderActor,
  endpoint: deserializedMessage.senderEndpoint,
  // ...
);
localActor.processMessage(msg, senderRef);
```

When the local actor calls `reply()`, it uses this RemoteActorRef:

```dart
void reply(Message msg) {
  // senderRef is a RemoteActorRef - polymorphic!
  send(senderRef!, msg);  // Routes back via ZMQ
}
```

---

## Error Handling

### Unknown Message Type

If a message type is not registered, deserialization fails:

```dart
try {
  final msg = factory.create('UnknownType', data);
} on ArgumentError catch (e) {
  print('Unknown message type: $e');
}
```

### Connection Issues

ZMQ queues messages when the receiver is not available. Consider adding timeouts for critical operations.

---

## Limitations

1. **`fastSend()` not supported remotely** - Would require RPC mechanism
2. **Messages must be registered** - Both sender and receiver must register
3. **JSON-serializable fields only** - Use basic Dart types
4. **No automatic reconnection** - Handle connection failures manually

---

## Best Practices

1. **Register all message types on both sides** - Sender and receiver
2. **Use unique ports** - Each process needs its own ZMQ endpoint
3. **Match message names exactly** - Case-sensitive across all languages
4. **Handle numeric conversions** - JSON may produce `int` or `double`
5. **Keep messages simple** - Stick to JSON-serializable types
6. **Test cross-language early** - Catch serialization mismatches early

---

## Troubleshooting

### Message Not Delivered

1. Check that message type is registered with `MessageFactory`
2. Verify endpoints match (sender connects to receiver's bind)
3. Ensure receiver is running before sender connects
4. Check that `messageType` string matches exactly

### Deserialization Fails

1. Ensure field names in `toMap()` match `fromMap()` parameter names
2. Handle both `int` and `double` for numeric fields: `(data['x'] as num).toInt()`
3. Check for null values if fields are optional

### Cross-Language Issues

1. Verify `message_type` matches exactly (case-sensitive)
2. Check field names match between languages
3. Ensure both sides have the message type registered

---

## See Also

- [README.md](README.md) - Quick start guide
- [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) - Comprehensive developer guide
- [CROSS_LANGUAGE_EXAMPLE.md](../doc/CROSS_LANGUAGE_EXAMPLE.md) - Cross-language examples
- [GLOBAL_REGISTRY.md](../doc/GLOBAL_REGISTRY.md) - Actor discovery service

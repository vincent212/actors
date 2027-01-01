# Dart Actors - AI Agent Technical Reference

## Quick Context for AI Agents

This is an actor framework for concurrent programming in Dart. It provides:
- Actor-based concurrency (actors communicate via messages, not shared state)
- Each actor processes messages sequentially
- Both local and remote actor communication
- Cross-language support via JSON/ZMQ (interops with C++, Java, Python, Rust)
- Code generation for AOT compatibility (Flutter-ready)
- async/await native support

## File Map

| Area | Key Files |
|------|-----------|
| **Core** | `actor.dart`, `actor_ref.dart`, `message.dart` |
| **Local** | `manager.dart`, `local_actor_ref.dart`, `envelope.dart` |
| **Isolate** | `isolate_actor.dart`, `isolate_actor_ref.dart`, `local_registry.dart`, `isolate_envelope.dart` |
| **Remote** | `zmq_sender.dart`, `zmq_receiver.dart`, `remote_actor_ref.dart`, `json_serializer.dart` |
| **Registry** | `global_registry_client.dart`, `lookup_result.dart` |
| **Code Gen** | `actor_generator.dart`, `annotations.dart` |
| **Tests** | `manager_test.dart`, `isolate_test.dart`, `message_test.dart`, `json_serializer_test.dart` |
| **Examples** | `ping_pong.dart`, `cross_language_ping_pong.dart` |

## Architecture Overview

### Manager (Sequential Processing)

```
Manager (single isolate, deterministic)
  |
  ├─ Actor 1 ─┐
  ├─ Actor 2 ─┼─ shared Queue<ManagerEnvelope>
  └─ Actor N ─┘
      │
      ▼
  FIFO processing (runOnce, runFor, runUntilEmpty)
```

### IsolateActor (Parallel Processing)

```
┌─────────────────────────────────────────────────────────────────┐
│ Dart Process                                                    │
│  ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│  │ Isolate A   │    │ Isolate B   │    │ Isolate C   │         │
│  │  ActorA     │    │  ActorB     │    │  ActorC     │         │
│  └──────┬──────┘    └──────┬──────┘    └──────┬──────┘         │
│         └──────────────────┼──────────────────┘                 │
│                            ▼                                    │
│                   ┌────────────────┐                            │
│                   │ Local Registry │  ← SendPort exchange       │
│                   └────────────────┘                            │
└─────────────────────────────────────────────────────────────────┘
```

**Key Components:**
- **Manager**: Manages actors in single isolate, deterministic processing
- **IsolateActor**: Actor running in dedicated isolate for true parallelism
- **LocalRegistry**: Process-local registry for isolate SendPort exchange (Dart-specific)
- **Actor**: Base class, processes messages via code-generated handlers
- **ActorRef**: Reference to an actor (local, isolate, or remote)
- **Message**: Base class for all messages
- **Envelope**: Wraps messages with sender info and optional reply completer
- **Completer**: Dart's mechanism for completing Futures (used in fastSend)

### Manager vs IsolateActor

| Feature | Manager | IsolateActor |
|---------|---------|--------------|
| Concurrency | Single isolate, shared queue | One isolate per actor |
| Parallelism | None (sequential) | True parallel execution |
| Determinism | FIFO, deterministic | Non-deterministic |
| Use case | Testing, simulation, I/O-bound | Production, CPU-bound |
| Registry | Not needed | LocalRegistry required |

## Code Patterns

### Adding a New Message Type

1. Extend `Message` class
2. Implement `messageType` getter returning a unique string
3. Implement `toMap()` for JSON serialization
4. Add static `fromMap()` method for deserialization
5. Register with `MessageFactory` for remote use (if needed)

Example:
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

### Adding a Message Handler

Dart uses code generation for handler discovery (Flutter/AOT compatible). Define handlers with `@Handler()` annotation:

```dart
part 'my_actor.g.dart';

@ActorHandlers()
class MyActor extends Actor with _$MyActorHandlers {
  MyActor(String name) : super(name);

  @Handler()
  void onOrderMessage(OrderMessage msg) {
    print('Processing order ${msg.orderId}');
    reply(OrderConfirmation(msg.orderId, true));
  }

  @Handler()
  void onCancelMessage(CancelMessage msg) {
    print('Cancelling ${msg.orderId}');
  }
}
```

**After adding/modifying handlers, run:**
```bash
dart run build_runner build
```

This generates `my_actor.g.dart`:
```dart
mixin _$MyActorHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is OrderMessage) {
      (this as MyActor).onOrderMessage(msg);
      return;
    }
    if (msg is CancelMessage) {
      (this as MyActor).onCancelMessage(msg);
      return;
    }
  }
}
```

**Rules**:
- Class must be annotated with `@ActorHandlers()`
- Handler methods must be annotated with `@Handler()`
- Single parameter of a `Message` subclass
- Must include `part 'filename.g.dart';` directive
- Must mix in the generated `_$ClassNameHandlers` mixin

### Sending Messages

**Async send** (message is queued, returns immediately):
```dart
actor.send(targetRef, OrderMessage('ORD-001', 99.50, 100));
```

**Sync fastSend** (waits for reply, returns Future):
```dart
final reply = await actor.fastSend(targetRef, PingMessage(1, 'sender'));
if (reply != null) {
  print('Got reply: $reply');
}
```

**Reply** (send message back to current message sender):
```dart
@Handler()
void onPingMessage(PingMessage msg) {
  // Automatically sends to original sender
  reply(PongMessage(msg.count + 1, name));
}
```

## Critical Implementation Details

### reply() Implementation

The `reply()` method handles **both** async and fastSend cases. **Order matters!**

```dart
void reply(Message msg) {
  // CRITICAL: Check fastSend completer FIRST
  // (fastSend doesn't need a sender reference - reply goes directly to caller)
  if (_fastSendCompleter != null && !_fastSendCompleter!.isCompleted) {
    _fastSendCompleter!.complete(msg);
    return;
  }

  // For normal async send, we need a sender to reply to
  if (_currentSender == null) {
    throw StateError('No sender to reply to');
  }

  // Route reply to sender normally
  send(_currentSender!, msg);
}
```

**Why this order matters**:
- fastSend calls don't set `_currentSender` (the caller isn't an actor)
- If we checked `_currentSender` first, fastSend replies would always throw
- The completer check must come first!

### fastSend Flow

1. **Caller** creates a `Completer<Message?>` and sends envelope with it
2. **LocalActorRef** queues envelope with `replyCompleter` set
3. **Manager** processes envelope, passes completer to `actor.processMessage()`
4. **Actor** stores completer in `_fastSendCompleter` field
5. **Handler** calls `reply(msg)` which completes the completer
6. **Caller's Future** resolves with the reply message

```dart
// In LocalActorRef
Future<Message?> fastSend(Message msg, [ActorRef? sender]) async {
  final completer = Completer<Message?>();
  _queue.add(Envelope(msg, sender: sender, replyCompleter: completer));
  return completer.future;  // Returns Future that resolves when reply() called
}
```

## Thread Safety & Async

Dart uses a single-threaded event loop with async/await:

- **No locks needed**: Each actor processes messages sequentially
- **Non-blocking**: Use `async`/`await` for I/O operations
- **Futures**: Represent async operations that complete later
- **Completers**: Manual control over Future completion (used for fastSend)
- **StreamController**: Thread-safe message queue per actor

**Concurrency model**:
```
Event Loop (single thread)
  ↓
  Processes messages from all actor queues
  ↓
  Calls actor.processMessage() sequentially per actor
  ↓
  Handler runs (can await async operations)
```

## C++ Reference Implementation

The Dart implementation mirrors the C++ implementation:

- **reply()**: `actors/cpp/src/Actor.cpp:152-161`
- **fast_send()**: `actors/cpp/src/Actor.cpp:101-124`
- **Handler registration**: `actors/cpp/include/actors/Actor.hpp`

Key differences:

| Feature | C++ | Dart |
|---------|-----|------|
| Handler discovery | Function pointers | Code generation |
| Handler registration | Manual with `on<T>()` | Automatic via `@Handler` |
| Async model | Callbacks/promises | async/await/Futures |
| fastSend return | `std::optional<Message*>` | `Future<Message?>` |
| Thread safety | Mutexes/locks | Event loop (single-threaded) |
| Memory | Manual/smart pointers | Garbage collected |

## Testing Patterns

### Async Message Testing

Use `Completer` to coordinate async message delivery:

```dart
test('actor processes messages', () async {
  final manager = Manager();
  final completer = Completer<void>();

  final actor = TestActor('test', onMessage: completer);
  final ref = manager.spawn(actor);

  // Send message
  ref.send(PingMessage(1, 'sender'), null);

  // Wait for processing (with timeout)
  await completer.future.timeout(Duration(seconds: 2));

  expect(actor.received.length, equals(1));
});
```

### fastSend Testing

Direct synchronous-style call (but still async in Dart):

```dart
test('fastSend returns reply', () async {
  final manager = Manager();

  final echo = EchoActor('echo');
  final echoRef = manager.spawn(echo);

  final sender = TestActor('sender');
  manager.spawn(sender);

  // Run manager in background
  unawaited(manager.run());

  // fastSend and await reply
  final reply = await sender.fastSend(echoRef, PingMessage(42, 'sender'));

  expect(reply, isA<PongMessage>());
  expect((reply as PongMessage).count, equals(42));

  manager.stop();
});
```

### Integration Testing

```dart
test('ping pong integration', () async {
  final manager = Manager();

  final ping = PingActor('ping');
  final pong = PongActor('pong');

  final pingRef = manager.spawn(ping);
  final pongRef = manager.spawn(pong);

  // Run manager
  unawaited(manager.run());

  // Start ping-pong
  pingRef.send(PingMessage(1, 'test'), pongRef);

  // Wait for exchange
  await Future.delayed(Duration(milliseconds: 100));

  expect(ping.received.length, greaterThan(0));
  expect(pong.received.length, greaterThan(0));

  manager.stop();
});
```

## Common Modifications

### Adding reply() Support

Files modified (this was already done):
- `actor.dart`: Added `reply()` method, `_currentSender`, `_fastSendCompleter` fields
- `envelope.dart`: Added `sender` and `replyCompleter` fields
- `manager.dart`: Pass sender and completer to `processMessage()`

### Adding a New ActorRef Type

1. Implement `ActorRef` abstract class
2. Implement `name`, `send()`, and `fastSend()` methods
3. Add routing logic in `Manager.route()` if needed

Example:
```dart
class CustomActorRef implements ActorRef {
  @override
  final String name;

  @override
  void send(Message msg, [ActorRef? sender]) {
    // Custom send logic
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) async {
    // Custom fastSend logic
  }
}
```

### Creating Isolate Actors

Use `IsolateActor` when you need true parallelism for CPU-bound work:

```dart
// 1. Create LocalRegistry for SendPort exchange
final registry = LocalRegistry();

// 2. Create MessageFactory for deserialization
final factory = MessageFactory();
factory.register('MyMessage', MyMessage.fromMap);

// 3. Spawn actor in dedicated isolate
// NOTE: Factory function must be top-level or static!
final handle = await IsolateActor.spawn(
  'workerActor',
  () => WorkerActor('workerActor'),  // Top-level function
  registry,
  factory,
);

// 4. Send messages
handle.ref.send(WorkMessage(data), null);

// 5. Lookup actors via registry
final otherRef = await registry.lookup('otherActor');
otherRef?.send(PingMessage(1, 'sender'), null);

// 6. Shutdown
await handle.shutdown();
registry.close();
```

**Important constraints:**
- Actor factory must be top-level or static (isolates can't capture closures)
- Messages must be serializable (isolates don't share memory)
- LocalRegistry is Dart-specific (other languages use shared memory)

### Cross-Language Communication

1. Define message class extending `Message`
2. Implement `toMap()` and `fromMap()`
3. Register in `MessageFactory.register()`
4. Use `RemoteActorRef` with ZMQ endpoint

Example:
```dart
final factory = MessageFactory();
factory.register('OrderMessage', OrderMessage.fromMap);

final serializer = JsonSerializer(factory);
final sender = ZmqSender();
sender.init();

final remoteRef = RemoteActorRef(
  name: 'remote_processor',
  endpoint: 'tcp://remote-host:6001',
  sender: sender,
  serializer: serializer,
  localEndpoint: 'tcp://localhost:6000',
  localActorName: 'local_sender',
);

actor.send(remoteRef, OrderMessage('ORD-001', 99.50, 100));
```

### Flutter Integration

Add to `pubspec.yaml`:
```yaml
dependencies:
  m2_actors:
    path: path/to/actors/dart

dev_dependencies:
  build_runner: ^2.4.0
```

Use in widget:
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
    _traderRef = _manager.spawn(TraderActor('trader'));
    unawaited(_manager.run());  // Runs in background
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

## Code Generation Workflow

### Initial Setup

```bash
# Add build_runner dependency
dart pub add --dev build_runner

# Create actor with annotations
# (include 'part' directive and @ActorHandlers/@Handler annotations)

# Generate code
dart run build_runner build
```

### During Development

```bash
# Watch mode (auto-regenerates on file changes)
dart run build_runner watch

# Clean and rebuild (if having issues)
dart run build_runner clean
dart run build_runner build --delete-conflicting-outputs
```

### Flutter

```bash
flutter pub run build_runner build
flutter pub run build_runner watch
```

## Debugging Tips

### Handler Not Called

1. Check that class has `@ActorHandlers()` annotation
2. Check that method has `@Handler()` annotation
3. Verify `part` directive is present: `part 'filename.g.dart';`
4. Verify mixin is applied: `with _$ClassNameHandlers`
5. Run `dart run build_runner build` after changes
6. Check that message type matches exactly (case-sensitive)
7. Verify generated file exists (`.g.dart`)

### Message Not Delivered

1. Verify message type is registered with `MessageFactory` (for remote)
2. Check that endpoints match (sender connects to receiver's bind address)
3. Ensure receiver is running before sender connects
4. Check that Manager.run() is called (messages won't process otherwise)
5. Use `print()` in handlers to verify execution

### reply() Throws "No sender to reply to"

This happens when:
1. Message was sent without a sender: `ref.send(msg, null)`
2. Trying to reply from init/shutdown (not from message handler)
3. Trying to reply after handler completes

**Solution**: Ensure sender is provided or check `senderRef` before calling `reply()`:
```dart
@Handler()
void onPingMessage(PingMessage msg) {
  if (senderRef != null) {
    reply(PongMessage(msg.count, name));
  }
}
```

### fastSend Never Completes

1. Check that handler calls `reply()` (completer won't complete otherwise)
2. Verify Manager.run() is running
3. Check for exceptions in handler (use try/catch)
4. Add timeout to prevent hanging: `await fastSend(...).timeout(Duration(seconds: 2))`

### Build Runner Issues

```bash
# Clear build cache
dart run build_runner clean

# Delete conflicting outputs
rm **/*.g.dart

# Force rebuild
dart run build_runner build --delete-conflicting-outputs

# Check for errors in console output
```

### Verify Handler Generation

```bash
# Check generated file
cat lib/src/my_actor.g.dart

# Should contain:
# - mixin _$MyActorHandlers on Actor
# - receive() method with if-statements for each message type
```

## Performance Considerations

1. **Message immutability**: Messages should be immutable to avoid concurrency issues
2. **Handler performance**: Handlers should be fast; use `async` for I/O operations
3. **Remote messages**: JSON serialization adds overhead; consider batching
4. **Code generation**: Adds build step but eliminates reflection overhead
5. **Futures**: await only when necessary; consider `unawaited()` for fire-and-forget
6. **StreamController**: Lightweight but has memory overhead per actor

## Common Pitfalls

1. **Mutable messages**: Don't share mutable state via messages (clone if needed)
2. **Forgetting build_runner**: Handlers won't work without generated code
3. **Wrong reply() order**: Must check `_fastSendCompleter` before `_currentSender`
4. **Missing MessageFactory registration**: Remote messages won't deserialize
5. **Not calling Manager.run()**: Messages will queue but never process
6. **Blocking in handlers**: Use `async`/`await` for I/O, avoid CPU-intensive work
7. **Memory leaks**: Always call `manager.stop()` to clean up resources
8. **Case sensitivity**: Message type names are case-sensitive (e.g., "PingMessage" != "pingMessage")

## Bug History: The reply() Bug

**Issue**: When actor called `reply()` during fastSend processing, it threw:
```
StateError: No sender to reply to
```

**Root Cause**: `reply()` checked for `_currentSender` before checking for `_fastSendCompleter`. fastSend doesn't set `_currentSender` (the caller isn't an actor), so the check failed.

**Fix**: Reorder checks in `reply()`:
```dart
// BEFORE (broken):
void reply(Message msg) {
  if (_currentSender == null) {
    throw StateError('No sender to reply to');  // ← Threw here!
  }
  if (_fastSendCompleter != null) {
    _fastSendCompleter!.complete(msg);
    return;
  }
  send(_currentSender!, msg);
}

// AFTER (fixed):
void reply(Message msg) {
  // Check fastSend completer FIRST
  if (_fastSendCompleter != null && !_fastSendCompleter!.isCompleted) {
    _fastSendCompleter!.complete(msg);
    return;
  }

  // Then check for normal sender
  if (_currentSender == null) {
    throw StateError('No sender to reply to');
  }
  send(_currentSender!, msg);
}
```

**Lesson**: When implementing dual-mode functions (async/sync), check the sync mode condition first if it's more specific.

## File Organization

```
actors/dart/
├── lib/
│   ├── m2_actors.dart              # Main export file
│   └── src/
│       ├── core/                   # Core abstractions
│       │   ├── actor.dart
│       │   ├── actor_ref.dart
│       │   └── message.dart
│       ├── local/                  # Local actor management (single isolate)
│       │   ├── manager.dart
│       │   ├── local_actor_ref.dart
│       │   └── envelope.dart
│       ├── isolate/                # Parallel actors (multi-isolate)
│       │   ├── isolate_actor.dart
│       │   ├── isolate_actor_ref.dart
│       │   ├── isolate_envelope.dart
│       │   ├── local_registry.dart
│       │   └── DESIGN.md
│       ├── remote/                 # Remote communication
│       │   ├── zmq_sender.dart
│       │   ├── zmq_receiver.dart
│       │   ├── remote_actor_ref.dart
│       │   ├── json_serializer.dart
│       │   └── message_factory.dart
│       ├── registry/               # Cross-process service discovery
│       │   ├── global_registry_client.dart
│       │   └── lookup_result.dart
│       └── builder/                # Code generation
│           ├── annotations.dart
│           ├── actor_generator.dart
│           └── builder.dart
├── test/                           # Tests
│   ├── manager_test.dart
│   ├── isolate_test.dart
│   ├── message_test.dart
│   └── json_serializer_test.dart
├── example/                        # Examples
│   ├── ping_pong.dart
│   └── cross_language_ping_pong.dart
├── pubspec.yaml
├── build.yaml
├── README.md                       # Quick start guide
├── DEVELOPER_GUIDE.md              # User-facing documentation
├── REMOTE_ACTORS_GUIDE.md          # Cross-language guide
└── CLAUDE_AGENT_GUIDE.md           # This file (AI agent reference)
```

## Quick Reference Commands

```bash
# Install dependencies
dart pub get

# Generate handler code
dart run build_runner build

# Watch mode (auto-regenerate)
dart run build_runner watch

# Clean generated files
dart run build_runner clean

# Run tests
dart test

# Run specific test
dart test test/manager_test.dart

# Run example
dart run example/ping_pong.dart

# Format code
dart format .

# Analyze
dart analyze

# Flutter commands
flutter pub get
flutter pub run build_runner build
flutter pub run build_runner watch
```

## Related Documentation

- **README.md**: Quick start guide
- **DEVELOPER_GUIDE.md**: Comprehensive developer documentation
- **REMOTE_ACTORS_GUIDE.md**: Cross-language communication guide
- **actors/cpp/**: C++ reference implementation
- **actors/java/**: Java implementation (virtual threads)
- **actors/python/**: Python implementation
- **actors/rust/**: Rust implementation
- **docs/CROSS_LANGUAGE_EXAMPLE.md**: Multi-language examples
- **docs/GLOBAL_REGISTRY.md**: Actor discovery service
- **docs/COORDINATOR.md**: GroupManager protocol

## Wire Format Compatibility

All languages use the same JSON wire format over ZMQ:

```json
{
  "sender_actor": "dart_actor",
  "sender_endpoint": "tcp://localhost:6000",
  "receiver": "target_actor",
  "message_type": "OrderMessage",
  "message": {
    "order_id": "ORD-001",
    "price": 99.50,
    "quantity": 100
  }
}
```

**Field naming convention**:
- Snake case for wire format: `sender_actor`, `message_type`
- Camel case for Dart code: `senderActor`, `messageType`
- Serializer handles conversion automatically

## Envelope metadata

`Envelope` (LocalActorRef queue) and `ManagerEnvelope` (Manager queue) both implement `EnvelopeMetadata`:

| Field | Type | Meaning |
|-------|------|---------|
| `sentAtNanos` | `int` | `monotonicNanos()` at enqueue (Stopwatch, microsecond resolution). Same process only; use for mailbox wait. |
| `sentAtEpochMillis` | `int` | Wall-clock send time (ms). For remote messages: the sender's `sent_at_ms` if present. |
| `traceparent` | `String?` | W3C Trace Context `traceparent` value. |

Reading it in a handler (handler signatures unchanged):

```dart
@Handler()
void onOrderMessage(OrderMessage msg) {
  final env = currentEnvelope!;            // null outside a handler
  final waitNs = currentMailboxWaitNanos;  // dequeue - sentAtNanos
  final tp = env.traceparent;
  setOutgoingTraceparent(childTp);         // optional override for sends in this handler
  send(next, FillMessage(...));            // carries childTp, else inherits tp
}
```

- Propagation: `Manager.route` passes `sender.outgoingTraceparent` to targets implementing `TraceableActorRef` (`ManagerActorRef`, `LocalActorRef`, `RemoteActorRef`). `ActorRef.send` is unchanged; inject at the edge with `(ref as TraceableActorRef).sendTraced(msg, sender, traceparent: tp)`.
- Wire keys: `sent_at_ms` (always written) and `traceparent` (written only when non-null). `DeserializedMessage.sentAtEpochMillis` / `.traceparent` are null when absent.
- Compatibility: both keys are optional; older receivers ignore them, new receivers tolerate their absence. `IsolateEnvelope` (cross-isolate) does not carry these fields yet.
- Not populated by `Actor.processMessage` (direct processing path); `currentEnvelope` is null there.

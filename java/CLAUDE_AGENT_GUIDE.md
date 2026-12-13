# Java Actors - AI Agent Reference

Actor framework: Java 21+, virtual threads, cross-language via ZMQ/JSON.

## File Map

| Area | Files |
|------|-------|
| Core | `Actor.java`, `ActorRef.java`, `Message.java` |
| Local | `Manager.java`, `LocalActorRef.java`, `BQueue.java`, `Envelope.java` |
| Remote | `ZmqSender.java`, `ZmqReceiver.java`, `RemoteActorRef.java`, `JsonSerializer.java` |
| Registry | `GlobalRegistryClient.java`, `LookupResult.java` |
| Coordination | `GroupManagerClient.java` |
| Tests | `ActorTest`, `FastSendTest`, `ManagerTest`, `LocalActorRefTest`, `BQueueTest`, `EnvelopeTest` |

All source under `src/main/java/com/m2/actors/`, tests under `src/test/java/com/m2/actors/`.

## Key Patterns

**Message handler**: method named `on`, single `Message` subclass param, discovered via reflection.

**Message type**: `getMessageType()` defaults to `getClass().getSimpleName()`. Override only for cross-language wire name mismatch.

**Sending**: `send(ref, msg)` = async, `reply(msg)` = back to sender, `fastSend(ref, msg)` = sync RPC.

**Threading**: one virtual thread per actor, per-actor `BQueue` mailbox, `ReentrantLock` for fastSend safety.

## Envelope metadata

Every `Envelope` carries, besides routing info:

| Field | Type | Meaning |
|-------|------|---------|
| `sentAtNanos()` | `long` | `System.nanoTime()` at enqueue. Monotonic, same JVM only; use for mailbox wait. |
| `sentAtEpochMillis()` | `long` | Wall-clock send time (ms). For remote messages: the sender's `sent_at_ms` if present, else local enqueue time. |
| `traceparent()` | `String` (nullable) | W3C Trace Context `traceparent` value. |

Reading it in a handler (the `on(Msg)` signature is unchanged):

```java
void on(OrderMessage msg) {
    Envelope env = currentEnvelope();           // null outside a handler
    long waitNs = currentMailboxWaitNanos();    // dequeue - sentAtNanos
    String tp = env.traceparent();
    setOutgoingTraceparent(childTp);            // optional: override for sends in this handler
    send(next, new Fill(...));                  // carries childTp, else inherits tp
}
```

- Propagation: a send made inside a handler carries `outgoingTraceparent()` (the explicit value, else the current message's). Sends from outside any handler carry null. `fastSend` handlers also see a `currentEnvelope()` (wait is ~0).
- Inject at the edge with `actor.post(sender, msg, senderRef, traceparent)`.
- Wire keys (remote sends): `sent_at_ms` (always written) and `traceparent` (written only when non-null). `JsonSerializer.serialize(..., sentAtEpochMillis, traceparent)`; `DeserializedMessage.sentAtEpochMillis()` / `traceparent()` return null when absent. `Manager.deliverRemote(sender, receiver, msg, sentAtMs, traceparent)` passes them into the envelope.
- Compatibility: both keys are optional. Receivers that predate them ignore unknown keys (C++, Rust, Python and older Java/Dart look fields up by name); new receivers treat absent keys as null. No existing method signature changed.

## C++ Reference

- `reply()`: `actors/cpp/src/Actor.cpp:152-161`
- `fast_send()`: `actors/cpp/src/Actor.cpp:101-124`
- Handler cache: `actors/cpp/include/actors/Actor.hpp`

## Testing

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-amazon-corretto
mvn test                        # all tests
mvn test -Dtest=FastSendTest    # specific test
```

- `CountDownLatch` for async coordination
- `fastSend()` for synchronous test assertions
- `manager.run()` in background `ExecutorService` for async tests

## Common Changes

| Task | Files |
|------|-------|
| New message type | Extend `Message`, implement `toMap()`, add `fromMap()` |
| New handler | Add `void on(MsgType)` method to actor |
| New ActorRef type | Implement `ActorRef` interface |
| Cross-language msg | Register in `MessageFactory` |
| Modify reply/fastSend | `Actor.java`, `Envelope.java`, `Manager.java` |

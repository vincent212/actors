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

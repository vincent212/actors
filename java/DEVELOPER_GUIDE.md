# Java Actors Developer Guide

Java 21+ actor framework with virtual threads. Cross-language communication with C++, Python, and Rust via ZeroMQ + JSON.

```
GlobalRegistry (discovery + heartbeat)
    |           |           |
  C++ Actor <-> Java Actor <-> Python/Rust Actor
         ZMQ/JSON     ZMQ/JSON
```

## Quick Start

```bash
mvn clean compile        # build
mvn test                 # test
mvn package              # package

# run local ping-pong
java -cp target/actors-1.0-SNAPSHOT.jar:target/dependency/* \
    com.m2.actors.examples.PingPong
```

## Actors

Extend `Actor`, define `on(MessageType)` handlers. Handlers are discovered via reflection.

```java
public class MyActor extends Actor {
    public MyActor(String name) { super(name); }

    void on(PingMessage msg) {
        reply(new PongMessage(msg.getCount()));
    }
}
```

Each actor runs on its own virtual thread with its own mailbox. Messages are processed sequentially.

## Messages

Extend `Message`. Only `toMap()` is required. `getMessageType()` defaults to the class name via reflection.

```java
public class PingMessage extends Message {
    private final int count;

    public PingMessage(int count) { this.count = count; }
    public int getCount() { return count; }

    @Override
    public Map<String, Object> toMap() {
        return Map.of("count", count);
    }

    // required for remote deserialization
    public static PingMessage fromMap(Map<String, Object> data) {
        return new PingMessage(((Number) data.get("count")).intValue());
    }
}
```

## Manager

Manages actor lifecycle. `spawn()` starts a virtual thread per actor.

```java
Manager manager = new Manager("tcp://localhost:5555");

ActorRef pingRef = manager.spawn(new PingActor("ping"));
ActorRef pongRef = manager.spawn(new PongActor("pong"));

manager.run();  // blocks until manager.stop()
```

| Method | Description |
|--------|-------------|
| `spawn(actor)` | Start actor on virtual thread, return ActorRef |
| `run()` | Block main thread until stopped |
| `stop()` | Stop manager |
| `stopAllActors()` | Stop all actor loops |
| `getActorRef(name)` | Lookup ActorRef by name |

## Sending Messages

**Async send** (queued to target's mailbox):
```java
send(targetRef, new PingMessage(1));
```

**reply** (send back to current message's sender):
```java
void on(PingMessage msg) {
    reply(new PongMessage(msg.getCount() + 1));
}
```

**fastSend** (synchronous RPC, runs handler in caller's thread):
```java
Optional<Message> result = fastSend(targetRef, new PingMessage(1));
```

fastSend is local-only, thread-safe via `ReentrantLock`, cannot target self.

## Remote Communication

Wire format (JSON, same across C++/Python/Rust):
```json
{
  "sender_actor": "java_ping",
  "sender_endpoint": "tcp://localhost:5555",
  "receiver": "cpp_pong",
  "message_type": "PingMessage",
  "message": { "count": 1 }
}
```

Setup:
```java
MessageFactory factory = new MessageFactory();
factory.register("PingMessage", PingMessage.class);

JsonSerializer serializer = new JsonSerializer(factory);
ZmqSender sender = new ZmqSender(context);

RemoteActorRef ref = new RemoteActorRef("remote_actor", "tcp://remote:6001", sender, serializer);
send(ref, new PingMessage(1));
```

## GlobalRegistry

Actor discovery across processes:
```java
GlobalRegistryClient registry = new GlobalRegistryClient(context, "tcp://localhost:5556");
registry.registerManager("my_mgr", "tcp://localhost:6000", List.of("actor1"));

LookupResult result = registry.lookupActor("remote_actor");
// result.endpoint(), result.managerId()
```

## GroupManager Coordination

Deterministic message ordering via binary protocol:
```java
GroupManagerClient gm = new GroupManagerClient(context, "tcp://localhost:5555");
gm.registerGroup("my_group");
gm.registerActor("actor1");

long seq = gm.requestPermission("actor1");
// process message...
gm.permissionDone("actor1", seq);
```

## Project Structure

```
actors/java/
├── pom.xml
├── src/main/java/com/m2/actors/
│   ├── core/           Actor, ActorRef, Message
│   ├── local/          Manager, LocalActorRef, BQueue, Envelope
│   ├── remote/         ZmqSender, ZmqReceiver, RemoteActorRef, JsonSerializer
│   ├── coordination/   GroupManagerClient
│   └── registry/       GlobalRegistryClient, LookupResult
└── src/test/java/      ActorTest, FastSendTest, ManagerTest, etc.
```

## Dependencies

| Dep | Version | Purpose |
|-----|---------|---------|
| JeroMQ | 0.5.4 | Pure Java ZeroMQ |
| Jackson | 2.15.2 | JSON |
| JUnit 5 | 5.10.0 | Testing |

**Java 21+** (virtual threads)

## Language Comparison

| Feature | C++ | Java | Python | Rust |
|---------|-----|------|--------|------|
| Handlers | Macro | Reflection | Decorator | Macro |
| ZMQ | cppzmq | JeroMQ | pyzmq | zmq |
| Threading | std::thread | Virtual threads | threading | std::thread |
| reply() | Yes | Yes | No | No |
| fastSend() | Yes | Yes | No | No |

## Troubleshooting

- **Handler not called**: method must be named `on`, single `Message` subclass param
- **Message not delivered**: register type with `MessageFactory`, verify endpoints match
- **ClassCastException**: ensure `fromMap()` handles both `Integer` and `Long`
- **ZMQ issues**: PUSH connects to PULL's bind address; receiver must start first

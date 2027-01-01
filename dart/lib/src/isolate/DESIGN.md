# Dart Isolate Actor Design

## Overview

Dart isolates don't share memory, unlike threads in C++/Java/Rust. This requires a unique two-level registry design for actor discovery.

## Architecture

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
│                   │ (main isolate) │                            │
│                   └───────┬────────┘                            │
│                           │ fallbackToGlobal?                   │
└───────────────────────────┼─────────────────────────────────────┘
                            ▼
                   ┌────────────────┐
                   │ Global Registry│  ← ZMQ cross-process
                   │ (separate proc)│
                   └────────────────┘
```

## Why Dart Needs a Local Registry

| Language | Thread Model | Shared Memory? | Local Registry? |
|----------|--------------|----------------|-----------------|
| C++      | OS threads   | Yes            | No - use HashMap |
| Java     | Virtual threads | Yes         | No - use ConcurrentHashMap |
| Rust     | OS threads   | Yes (Arc)      | No - use DashMap |
| **Dart** | **Isolates** | **No**         | **Yes - must exchange SendPorts** |

In C++/Java/Rust, actors in the same process can directly reference each other because they share memory. A simple thread-safe map suffices.

In Dart, each isolate has its own memory. To communicate, isolates must exchange `SendPort` objects through a coordinating mechanism - the Local Registry.

## Components

### 1. LocalRegistry

Runs in a dedicated isolate (or main isolate). Manages actor registration and lookup within a single Dart process.

```dart
class LocalRegistry {
  final Map<String, SendPort> _actors = {};
  final GlobalRegistryClient? _globalRegistry;
  final bool fallbackToGlobal;

  /// Register an actor's SendPort
  void register(String name, SendPort port);

  /// Unregister an actor
  void unregister(String name);

  /// Lookup: local first, then optionally global
  Future<ActorRef?> lookup(String name);
}
```

### 2. IsolateActor

An actor that runs in its own isolate for true parallelism.

```dart
class IsolateActor {
  final String name;
  final ReceivePort _receivePort;
  final SendPort _registrySendPort;

  /// Spawns the actor in a new isolate
  static Future<IsolateActorRef> spawn(String name, Actor actor);
}
```

### 3. IsolateActorRef

Reference to an actor in another isolate. Wraps a `SendPort`.

```dart
class IsolateActorRef implements ActorRef {
  final String name;
  final SendPort _sendPort;

  @override
  void send(Message msg, [ActorRef? sender]);

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]);
}
```

## Message Flow

### Same Process, Different Isolates

```
ActorA (Isolate 1)                    ActorB (Isolate 2)
      │                                     ▲
      │ send(msg)                           │
      ▼                                     │
IsolateActorRef ──── SendPort ──────────────┘
      │
      │ (obtained via LocalRegistry.lookup)
```

### Cross-Process

```
ActorA (Dart Process)                 ActorX (Java Process)
      │                                     ▲
      │ send(msg)                           │
      ▼                                     │
RemoteActorRef ──── ZMQ ────────────────────┘
      │
      │ (obtained via GlobalRegistry.lookup)
```

## Lookup Algorithm

```dart
Future<ActorRef?> lookup(String name) async {
  // 1. Check local registry (same Dart process)
  final localPort = _actors[name];
  if (localPort != null) {
    return IsolateActorRef(name, localPort);
  }

  // 2. Optionally check global registry (cross-process)
  if (fallbackToGlobal && _globalRegistry != null) {
    final result = await _globalRegistry!.lookup(name);
    if (result.found) {
      return RemoteActorRef(name, result.endpoint!);
    }
  }

  return null;
}
```

## Serialization Requirement

Since isolates don't share memory, messages must be serializable:

- Primitive types (int, double, String, bool)
- Lists and Maps of primitives
- SendPort/ReceivePort
- Typed data (Uint8List, etc.)

Our `Message` classes already support JSON serialization, which works.

## Comparison: Manager vs IsolateActor

| Feature | Manager | IsolateActor |
|---------|---------|--------------|
| Concurrency | Single isolate | One isolate per actor |
| Parallelism | None (sequential) | True parallel |
| Determinism | FIFO, deterministic | Non-deterministic |
| Use case | Simulation, testing | Production, CPU-bound |
| Registry needed | No (same isolate) | Yes (LocalRegistry) |
| Message serialization | Not required | Required |

## Usage Example

```dart
// Initialize local registry
final registry = LocalRegistry(
  globalRegistry: GlobalRegistryClient('tcp://localhost:5555'),
  fallbackToGlobal: true,
);

// Spawn isolate actors
final actorA = await IsolateActor.spawn('actorA', MyActor(), registry);
final actorB = await IsolateActor.spawn('actorB', MyActor(), registry);

// Lookup and send (local)
final refB = await registry.lookup('actorB');
refB?.send(PingMessage(1, 'actorA'), actorA);

// Lookup and send (cross-process, falls back to global)
final refX = await registry.lookup('java_actor');
refX?.send(PingMessage(1, 'actorA'), actorA);

// Shutdown
await actorA.shutdown();
await actorB.shutdown();
registry.close();
```

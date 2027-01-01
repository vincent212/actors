# Unified Registry Architecture

## Overview

The Unified Registry provides actor discovery across three execution contexts:
1. **Manager actors** - Dart actors in the main isolate
2. **Isolate actors** - Dart actors in worker isolates
3. **Swift actors** - Native iOS actors via Platform Channels

All lookups go through a single registry running in the **main isolate** (required because Platform Channels can only be called from main isolate).

---

## Architecture Diagram

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              MAIN ISOLATE                                   │
│                                                                             │
│  ┌───────────────────────────────────────────────────────────────────────┐  │
│  │                        UnifiedRegistry                                │  │
│  │                                                                       │  │
│  │  ┌─────────────────┐  ┌─────────────────┐  ┌─────────────────────┐   │  │
│  │  │  Manager Actors │  │  Isolate Actors │  │    Swift Actors     │   │  │
│  │  │                 │  │                 │  │                     │   │  │
│  │  │  _manager ref   │  │  Map<String,    │  │  Set<String>        │   │  │
│  │  │  (uses getActor)│  │    SendPort>    │  │  + RefFactory       │   │  │
│  │  └─────────────────┘  └─────────────────┘  └─────────────────────┘   │  │
│  │                                                                       │  │
│  │  _lookupPort: ReceivePort  ◄── Worker isolates send requests here   │  │
│  │  lookupPort: SendPort      ◄── Passed to workers at spawn time      │  │
│  │                                                                       │  │
│  └───────────────────────────────────────────────────────────────────────┘  │
│                                                                             │
│  ┌─────────────────┐        ┌─────────────────┐                            │
│  │  Manager        │        │ Platform Bridge │                            │
│  │                 │        │                 │                            │
│  │  Actor A        │        │ MethodChannel   │◄──── m2_actors             │
│  │  Actor B        │        │ EventChannel    │◄──── m2_actors/events      │
│  │  (run here)     │        │                 │                            │
│  └─────────────────┘        └────────┬────────┘                            │
│                                      │                                      │
└──────────────────────────────────────┼──────────────────────────────────────┘
            │                          │                           │
            │ SendPort                 │ Platform Channel          │ SendPort
            ▼                          ▼                           ▼
┌─────────────────────┐    ┌─────────────────────┐    ┌─────────────────────┐
│   Worker Isolate    │    │        Swift        │    │   Worker Isolate    │
│                     │    │                     │    │                     │
│   IsolateActor C    │    │   SwiftActor X      │    │   IsolateActor D    │
│   _registryProxy ───┼───►│   SwiftActor Y      │◄───┼──── _registryProxy  │
│                     │    │                     │    │                     │
└─────────────────────┘    └─────────────────────┘    └─────────────────────┘
```

---

## API Reference

### UnifiedRegistry

The central registry that tracks all actors regardless of where they run.

```dart
/// Callback type for creating Swift actor references.
typedef SwiftActorRefFactory = ActorRef Function(String actorName, String senderName);

class UnifiedRegistry {
  /// Create a unified registry.
  ///
  /// [messageFactory] - Optional factory for deserializing forwarded messages.
  UnifiedRegistry({
    Message? Function(String type, Map<String, dynamic> data)? messageFactory,
  });

  /// SendPort for worker isolates to send lookup/forward requests.
  /// Pass this to IsolateActor.spawn().
  SendPort get lookupPort;

  /// Whether the registry is running.
  bool get isRunning;

  // ─────────────────────────────────────────────────────────────
  // CONFIGURATION
  // ─────────────────────────────────────────────────────────────

  /// Set the Manager for same-isolate actor lookup.
  void setManager(Manager manager);

  /// Set the factory for creating Swift actor references.
  /// This is typically set by PlatformBridge during initialization.
  void setSwiftActorRefFactory(SwiftActorRefFactory factory);

  /// Set the message factory for deserializing forwarded messages.
  void setMessageFactory(
    Message? Function(String type, Map<String, dynamic> data) factory,
  );

  // ─────────────────────────────────────────────────────────────
  // LIFECYCLE
  // ─────────────────────────────────────────────────────────────

  /// Start listening for requests from worker isolates.
  void start();

  /// Stop and clean up resources.
  void dispose();

  // ─────────────────────────────────────────────────────────────
  // REGISTRATION
  // ─────────────────────────────────────────────────────────────

  /// Register an isolate actor's SendPort.
  /// Called by IsolateActor.spawn() after the worker sends its port.
  void registerIsolateActor(String name, SendPort port);

  /// Unregister an isolate actor.
  /// Called when isolate shuts down.
  void unregisterIsolateActor(String name);

  /// Register a Swift actor.
  /// Called when Swift invokes "registerActor" via Platform Channel.
  void registerSwiftActor(String name);

  /// Unregister a Swift actor.
  void unregisterSwiftActor(String name);

  // ─────────────────────────────────────────────────────────────
  // LOOKUP (from main isolate)
  // ─────────────────────────────────────────────────────────────

  /// Look up an actor by name.
  /// Returns appropriate ActorRef type based on where actor lives:
  /// - ManagerActorRef for same-isolate actors
  /// - IsolateActorRef for worker isolate actors
  /// - PlatformActorRef for Swift actors
  ///
  /// [senderName] - Name of the actor making the request (for replies).
  ActorRef? lookup(String name, {required String senderName});

  /// Check if an actor exists.
  bool hasActor(String name);

  /// Get the type of an actor: 'manager', 'isolate', 'swift', or null.
  String? getActorType(String name);

  /// Get all registered actor names (isolate + swift).
  Set<String> get allActorNames;
}
```

### IsolateRegistryProxy

A helper class used inside worker isolates to communicate with the registry.

```dart
class IsolateRegistryProxy {
  /// Create a proxy with the registry's SendPort and this actor's SendPort.
  IsolateRegistryProxy(SendPort registryPort, SendPort selfPort);

  /// Look up an actor (async - sends request to main isolate).
  /// Returns null if not found.
  Future<RegistryLookupResponse?> lookup(String actorName);

  /// Get a cached SendPort for an actor (if previously looked up).
  SendPort? getCachedPort(String actorName);

  /// Send a message directly to another isolate actor.
  /// More efficient than sendMessage() when you have the SendPort.
  void sendDirect(SendPort targetPort, Message message, String senderName);

  /// Send a message through the registry.
  /// Use this when target is Manager or Swift actor.
  void sendMessage({
    required String target,
    required String sender,
    required Message message,
  });

  /// Send to an actor, automatically choosing direct or routed.
  /// If we have a cached SendPort, sends directly.
  /// Otherwise, routes through the registry.
  Future<void> send({
    required String target,
    required String sender,
    required Message message,
  });

  /// Clear the cached SendPort for an actor.
  void invalidateCache(String actorName);

  /// Clear all cached SendPorts.
  void clearCache();
}
```

### Message Types (Isolate ↔ Registry)

```dart
/// Request from worker isolate to registry.
class RegistryLookupRequest extends RegistryRequest {
  final String actorName;
  final SendPort replyPort;

  List<dynamic> toSendable();
  static RegistryLookupRequest fromSendable(List<dynamic> data);
}

/// Response from registry to worker isolate.
class RegistryLookupResponse {
  final String actorName;
  final bool found;
  final String? actorType;  // 'manager', 'isolate', 'swift'
  final SendPort? sendPort; // Only for isolate actors

  List<dynamic> toSendable();
  static RegistryLookupResponse fromSendable(List<dynamic> data);
}

/// Request from worker isolate to forward message (for Manager/Swift targets).
class RegistryForwardRequest extends RegistryRequest {
  final String targetActor;
  final String senderActor;
  final SendPort? senderPort;
  final String messageType;
  final Map<String, dynamic> messageData;

  List<dynamic> toSendable();
  static RegistryForwardRequest fromSendable(List<dynamic> data);
}

/// Request from worker isolate to register itself.
class RegistryRegisterRequest extends RegistryRequest {
  final String actorName;
  final SendPort actorPort;

  List<dynamic> toSendable();
  static RegistryRegisterRequest fromSendable(List<dynamic> data);
}
```

---

## Key Design Decisions

### 1. Decoupling from Flutter

The UnifiedRegistry does NOT import PlatformBridge directly. This allows the registry to work in pure Dart tests without Flutter dependencies.

Instead, PlatformBridge registers a callback:

```dart
// In PlatformBridge constructor:
_registry.setSwiftActorRefFactory(getSwiftActorRef);
```

### 2. Actor Field for Registry Access

Worker isolate actors access the registry via `actor.registryProxy`:

```dart
class Actor {
  /// Registry proxy for cross-isolate lookups (only set in isolate actors).
  IsolateRegistryProxy? get registryProxy;
}
```

### 3. Automatic Registration/Unregistration

- IsolateActor.spawn() automatically registers with the registry
- IsolateActor.shutdown() automatically unregisters
- PlatformBridge handles Swift actor registration via Platform Channel

---

## Registration Flows

### 1. Manager Actor Registration

Manager actors are automatically available via the Manager reference:

```dart
// In main isolate
final manager = Manager();
final registry = UnifiedRegistry();
registry.start();
registry.setManager(manager);

// Spawn actor - automatically discoverable
manager.spawn(MyActor('actorA'));

// Lookup works immediately
final ref = registry.lookup('actorA', senderName: 'system');
```

### 2. Isolate Actor Registration

```dart
// Main isolate spawns worker
final handle = await IsolateActor.spawn(
  'actorC',
  () => MyWorkerActor('actorC'),
  registry,           // <-- Registry passed here
  messageFactory,
);

// Inside IsolateActor.spawn():
// 1. Create ReceivePort for worker's messages
// 2. Spawn isolate, passing registry.lookupPort
// 3. Worker sends back its SendPort
// 4. Call registry.registerIsolateActor('actorC', workerSendPort)
```

```
Main Isolate                              Worker Isolate
     │                                          │
     │  Isolate.spawn(config)                   │
     │─────────────────────────────────────────►│
     │                                          │
     │                          actorSendPort   │
     │◄─────────────────────────────────────────│
     │                                          │
     │  registry.registerIsolateActor(          │
     │    'actorC', actorSendPort)              │
     │                                          │
```

### 3. Swift Actor Registration

Swift actors register via Platform Channel when they start:

```swift
// In Swift (AppDelegate or SwiftActorSystem)
class MySwiftActor: Actor {
    override func start() async {
        // Register with Dart registry
        try? transport.registerSwiftActor(name: self.name)
    }

    override func shutdown() async {
        // Unregister
        try? transport.unregisterSwiftActor(name: self.name)
    }
}
```

---

## Lookup Flows

### 1. Main Isolate → Any Actor

Direct lookup, synchronous:

```dart
// From main isolate (Manager actor or direct code)
final ref = registry.lookup('targetActor', senderName: 'myActor');

if (ref != null) {
  ref.send(MyMessage(), senderRef);
}

// ref will be one of:
// - ManagerActorRef (same isolate, direct call)
// - IsolateActorRef (has SendPort)
// - PlatformActorRef (uses Platform Channel)
```

### 2. Worker Isolate → Any Actor

Must go through registry in main isolate:

```dart
// Inside worker isolate
class MyWorkerActor extends Actor {
  @override
  void receive(Message msg) async {
    // Option 1: Use the convenient send() method
    await registryProxy!.send(
      target: 'targetActor',
      sender: name,
      message: MyMessage(),
    );

    // Option 2: Manual lookup with caching
    final info = await registryProxy!.lookup('targetActor');
    if (info != null) {
      if (info.sendPort != null) {
        // Direct to another isolate
        registryProxy!.sendDirect(info.sendPort!, msg, name);
      } else {
        // Manager or Swift - route through main
        registryProxy!.sendMessage(
          target: 'targetActor',
          sender: name,
          message: msg,
        );
      }
    }
  }
}
```

```
Worker Isolate                  Main Isolate                    Target
     │                               │                            │
     │  LookupRequest('target')      │                            │
     │──────────────────────────────►│                            │
     │                               │  (lookup)                  │
     │◄──────────────────────────────│                            │
     │  LookupResponse               │                            │
     │  {found: true,                │                            │
     │   type: 'swift',              │                            │
     │   sendPort: null}             │                            │
     │                               │                            │
     │  ForwardRequest               │                            │
     │  {target: 'target',           │                            │
     │   message: {...}}             │                            │
     │──────────────────────────────►│                            │
     │                               │  platformBridge.send()     │
     │                               │───────────────────────────►│
```

---

## Implementation Files

```
actors/dart/lib/src/
├── registry/
│   ├── unified_registry.dart       # Main registry class
│   ├── isolate_registry_proxy.dart # Helper for worker isolates
│   ├── registry_messages.dart      # Message types for isolate communication
│   └── actor_registry.dart         # HybridActorSystem (uses UnifiedRegistry)
├── isolate/
│   ├── isolate_actor.dart          # Uses UnifiedRegistry for spawn/shutdown
│   ├── isolate_actor_ref.dart      # ActorRef for isolate actors
│   └── isolate_envelope.dart       # Message serialization for isolates
├── platform/
│   ├── platform_bridge.dart        # Registers SwiftActorRefFactory
│   ├── platform_actor_ref.dart     # ActorRef for Swift actors
│   └── platform_channel_transport.dart # MethodChannel/EventChannel
├── core/
│   └── actor.dart                  # Has registryProxy field
└── local/
    └── manager.dart                # Unchanged - provides getActor()
```

---

## Initialization Example

### Pure Dart (No Flutter)

```dart
import 'package:m2_actors/m2_actors.dart';

Future<void> main() async {
  // 1. Create manager for same-isolate actors
  final manager = Manager();

  // 2. Create unified registry
  final registry = UnifiedRegistry(messageFactory: messageFactory.create);
  registry.start();
  registry.setManager(manager);

  // 3. Spawn manager actors
  manager.spawn(MyManagerActor('managerActorA'));

  // 4. Spawn isolate actors
  await IsolateActor.spawn(
    'isolateActorB',
    () => MyIsolateActor('isolateActorB'),
    registry,
    messageFactory,
  );

  // 5. Lookup and send
  final ref = registry.lookup('isolateActorB', senderName: 'main');
  ref?.send(PingMessage(1, 'main'), null);

  // 6. Run
  await manager.run();

  // 7. Cleanup
  registry.dispose();
}
```

### With Flutter (HybridActorSystem)

```dart
import 'package:m2_actors/src/flutter/m2_actors_plugin.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Use HybridActorSystem for convenience
  final plugin = await M2ActorsPlugin.initialize(
    factory: (type, data) {
      switch (type) {
        case 'PingMessage': return PingMessage.fromMap(data);
        case 'PongMessage': return PongMessage.fromMap(data);
        default: return null;
      }
    },
  );

  // Spawn Dart actors
  plugin.spawn(MyDartActor('myActor'));

  // Get reference to Swift actor
  final swiftRef = plugin.lookup('swiftActor', senderName: 'myActor');
  swiftRef?.send(PingMessage(1, 'dart'), null);

  runApp(MyApp(plugin: plugin));
}
```

---

## Worker Isolate Example

```dart
// This runs in its own isolate
class MyWorkerActor extends Actor {
  MyWorkerActor(String name) : super(name);

  @override
  void receive(Message msg) async {
    if (msg is PingMessage) {
      // Reply to sender
      reply(PongMessage(msg.count, name));
    }

    if (msg is ForwardRequest) {
      // Send to another actor (could be Manager, Isolate, or Swift)
      await registryProxy?.send(
        target: msg.targetName,
        sender: name,
        message: msg.payload,
      );
    }
  }
}
```

---

## Performance Considerations

### Message Routing Hops

| From | To | Hops | Path |
|------|-----|------|------|
| Manager | Manager | 0 | Direct method call |
| Manager | Isolate | 1 | SendPort |
| Manager | Swift | 1 | Platform Channel |
| Isolate | Manager | 1 | SendPort to main, then direct |
| Isolate | Isolate | 1-2 | Direct if cached, else via main |
| Isolate | Swift | 2 | SendPort to main, Platform Channel |
| Swift | Manager | 1 | Platform Channel, then direct |
| Swift | Isolate | 2 | Platform Channel, then SendPort |
| Swift | Swift | 0-2 | Direct in Swift, or via Dart |

### Optimization Tips

1. **Cache SendPorts** - IsolateRegistryProxy caches ports after lookup
2. **Prefer Manager actors** for latency-sensitive operations
3. **Batch messages** when possible to reduce cross-isolate overhead
4. **Use Isolate actors** for CPU-bound work that benefits from parallelism

---

## Constraints

1. **Platform Channels require main isolate** - All Swift communication routes through main
2. **Isolates share nothing** - Must serialize messages (use `toSendable()`/`fromSendable()`)
3. **SendPort is the only bridge** - No shared memory between isolates
4. **Registry is single point of truth** - Keeps actor locations consistent
5. **Swift actors must self-register** - Dart can't "discover" Swift actors

---

## Error Handling

```dart
// Lookup returns null if not found
final ref = registry.lookup('unknown', senderName: 'me');
if (ref == null) {
  print('Actor not found');
  return;
}

// Isolate actor lookup is async and can timeout
try {
  final info = await registryProxy.lookup('target')
      .timeout(Duration(seconds: 5));
} on TimeoutException {
  print('Registry lookup timed out');
}

// Duplicate registration throws StateError
try {
  registry.registerIsolateActor('duplicate', port);
} on StateError catch (e) {
  print('Already registered: $e');
}
```

---

## Testing

See `test/unified_registry_test.dart` for comprehensive tests covering:
- Registry lifecycle (start/dispose)
- Manager actor registration and lookup
- Isolate actor registration and lookup
- Swift actor registration and lookup
- Cross-isolate communication via proxy
- Error handling (not found, duplicates, not started)

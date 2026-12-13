# M2 Actors - Dart

Dart implementation of the M2 actor framework for cross-language actor communication.

## Overview

This is part of a **multi-language actor framework** spanning C++, Java, Python, Rust, and Dart. All implementations share a common JSON-over-ZMQ wire protocol, enabling seamless cross-language communication.

**When to use Dart**: Mobile apps (Flutter), web apps, command-line tools, or any application where you want Dart's developer experience with cross-language actor communication.

## Features

- **Actor Model**: Independent entities processing messages sequentially
- **Message-Driven**: All communication via typed message passing
- **Cross-Language**: Communicate with C++, Java, Python, and Rust actors
- **Flutter Compatible**: Uses code generation (no dart:mirrors)
- **Type-Safe**: Full Dart type safety with generated handler dispatch

## Quick Start

### 1. Add Dependency

```yaml
dependencies:
  m2_actors:
    path: ../path/to/actors/dart

dev_dependencies:
  build_runner: ^2.4.0
```

### 2. Define Messages

```dart
import 'package:m2_actors/m2_actors.dart';

class GreetMessage extends Message {
  final String name;

  GreetMessage(this.name);

  @override
  String get messageType => 'GreetMessage';

  @override
  Map<String, dynamic> toMap() => {'name': name};

  static GreetMessage fromMap(Map<String, dynamic> data) {
    return GreetMessage(data['name'] as String);
  }
}
```

### 3. Create Actors

```dart
part 'greeter.g.dart';

@ActorHandlers()
class Greeter extends Actor with _$GreeterHandlers {
  Greeter() : super('greeter');

  @Handler()
  void onGreetMessage(GreetMessage msg) {
    print('Hello, ${msg.name}!');
  }
}
```

### 4. Run Code Generator

```bash
dart run build_runner build
```

### 5. Set Up Manager

```dart
void main() async {
  final manager = Manager();
  manager.spawn(Greeter());
  await manager.run();
}
```

## Examples

### Local Ping-Pong

```bash
dart run example/ping_pong.dart
```

### Cross-Language Communication

```bash
# Terminal 1: Start C++ ponger
./cpp_ponger --bind tcp://*:6001

# Terminal 2: Start Dart pinger
dart run example/cross_language_ping_pong.dart --target tcp://localhost:6001
```

## Project Structure

```
lib/
├── m2_actors.dart              # Main library export
└── src/
    ├── core/
    │   ├── actor.dart          # Actor base class
    │   ├── actor_ref.dart      # ActorRef interface
    │   ├── message.dart        # Message base class
    │   └── annotations.dart    # @Handler, @ActorHandlers
    ├── local/
    │   ├── manager.dart        # Actor lifecycle manager
    │   ├── local_actor_ref.dart
    │   └── envelope.dart       # Message wrapper
    ├── isolate/
    │   ├── isolate_actor.dart  # Actor in dedicated isolate
    │   ├── isolate_actor_ref.dart
    │   ├── local_registry.dart # Process-local SendPort registry
    │   └── isolate_envelope.dart
    ├── remote/
    │   ├── json_serializer.dart
    │   ├── zmq_sender.dart
    │   ├── zmq_receiver.dart
    │   └── remote_actor_ref.dart
    └── registry/
        ├── global_registry_client.dart
        └── lookup_result.dart
```

## Wire Protocol

Messages are serialized as JSON:

```json
{
  "sender_actor": "dart_ping",
  "sender_endpoint": "tcp://localhost:6000",
  "receiver": "remote_pong",
  "message_type": "PingMessage",
  "message": {
    "count": 1,
    "sender": "dart_ping"
  }
}
```

## Requirements

- Dart SDK 3.0+
- For ZMQ: libzmq native library

## Running Tests

```bash
dart test
```

## License

MIT License

## See Also

- [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) - Comprehensive developer guide
- [actors-cpp](../cpp/) - C++ implementation
- [actors-java](../java/) - Java implementation
- [actors-python](../python/) - Python implementation
- [actors-rust](../rust/) - Rust implementation

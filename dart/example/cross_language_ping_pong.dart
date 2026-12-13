/// Cross-language ping-pong example.
///
/// This example demonstrates Dart actors communicating with actors
/// written in other languages (C++, Java, Python, Rust) via JSON-over-ZMQ.
///
/// Run with:
///   1. Start a ponger in another language:
///      ./cpp_ponger --bind tcp://*:6001
///
///   2. Run this Dart pinger:
///      dart run example/cross_language_ping_pong.dart --target tcp://localhost:6001
///
/// Or use the GlobalRegistry:
///   1. Start the registry:
///      ./global_registry --port 5556
///
///   2. Start the ponger:
///      ./cpp_ponger --registry tcp://localhost:5556
///
///   3. Run this pinger:
///      dart run example/cross_language_ping_pong.dart \
///        --registry tcp://localhost:5556 --target-actor cpp_pong
library;

import 'dart:io';
import 'package:m2_actors/m2_actors.dart';

part 'cross_language_ping_pong.g.dart';

/// Dart pinger that communicates with a remote ponger.
@ActorHandlers()
class DartPinger extends Actor with _$DartPingerHandlers {
  ActorRef? remoteTarget;
  final int maxPings;
  int _receivedPongs = 0;

  DartPinger(String name, this.maxPings) : super(name);

  void setRemoteTarget(ActorRef target) {
    remoteTarget = target;
  }

  void start() {
    if (remoteTarget == null) {
      print('[$name] Error: No remote target set');
      return;
    }
    print('[$name] Sending first ping to remote actor');
    send(remoteTarget!, PingMessage(1, name));
  }

  @Handler()
  void onPongMessage(PongMessage msg) {
    _receivedPongs++;
    print('[$name] Received pong #${msg.count} from ${msg.sender}');

    if (_receivedPongs < maxPings) {
      send(remoteTarget!, PingMessage(_receivedPongs + 1, name));
    } else {
      print('[$name] Done! Received all $maxPings pongs.');
      manager?.stop();
    }
  }
}

/// Dart ponger that can respond to remote pingers.
@ActorHandlers()
class DartPonger extends Actor with _$DartPongerHandlers {
  DartPonger(String name) : super(name);

  @Handler()
  void onPingMessage(PingMessage msg) {
    print('[$name] Received ping #${msg.count} from ${msg.sender}');
    reply(PongMessage(msg.count, name));
  }
}

void printUsage() {
  print('''
Cross-Language Ping-Pong Example

Usage:
  dart run example/cross_language_ping_pong.dart [options]

Options:
  --mode <pinger|ponger>     Run as pinger or ponger (default: pinger)
  --target <endpoint>        Direct target endpoint (e.g., tcp://localhost:6001)
  --target-actor <name>      Target actor name for registry lookup
  --registry <endpoint>      GlobalRegistry endpoint (e.g., tcp://localhost:5556)
  --bind <endpoint>          Bind endpoint for receiving (default: tcp://*:6000)
  --pings <n>                Number of pings to send (default: 5)
  --help                     Show this help message

Examples:
  # Direct connection as pinger
  dart run example/cross_language_ping_pong.dart --target tcp://localhost:6001

  # Using GlobalRegistry as pinger
  dart run example/cross_language_ping_pong.dart \\
    --registry tcp://localhost:5556 --target-actor cpp_pong

  # Run as ponger
  dart run example/cross_language_ping_pong.dart --mode ponger --bind tcp://*:6000
''');
}

void main(List<String> args) async {
  // Parse arguments
  String mode = 'pinger';
  String? targetEndpoint;
  String? targetActor;
  String? registryEndpoint;
  String bindEndpoint = 'tcp://*:6000';
  int maxPings = 5;

  for (int i = 0; i < args.length; i++) {
    switch (args[i]) {
      case '--mode':
        mode = args[++i];
      case '--target':
        targetEndpoint = args[++i];
      case '--target-actor':
        targetActor = args[++i];
      case '--registry':
        registryEndpoint = args[++i];
      case '--bind':
        bindEndpoint = args[++i];
      case '--pings':
        maxPings = int.parse(args[++i]);
      case '--help':
        printUsage();
        exit(0);
    }
  }

  print('=== Dart Actors: Cross-Language Ping-Pong Example ===\n');
  print('Mode: $mode');

  // Create message factory and serializer
  final factory = MessageFactory();
  final serializer = JsonSerializer(factory);

  // Create ZMQ sender
  final zmqSender = ZmqSender();
  zmqSender.init();

  // Create manager
  final manager = Manager(endpoint: bindEndpoint);

  if (mode == 'pinger') {
    // Create pinger
    final pinger = DartPinger('dart_ping', maxPings);
    manager.spawn(pinger);

    // Set up remote target
    if (targetEndpoint != null) {
      print('Target endpoint: $targetEndpoint');

      final remoteRef = RemoteActorRef(
        name: targetActor ?? 'remote_pong',
        endpoint: targetEndpoint,
        sender: zmqSender,
        serializer: serializer,
        localEndpoint: bindEndpoint,
        localActorName: 'dart_ping',
      );
      pinger.setRemoteTarget(remoteRef);
    } else if (registryEndpoint != null && targetActor != null) {
      print('Using registry: $registryEndpoint');
      print('Looking up: $targetActor');

      final registry = GlobalRegistryClient(registryEndpoint);
      registry.connect();

      // Register ourselves
      await registry.registerManager(
        managerId: 'dart_manager',
        managerEndpoint: bindEndpoint,
        actorNames: ['dart_ping'],
      );

      // Look up target
      final result = await registry.lookupActor(targetActor);
      if (!result.isSuccess) {
        print('Error: Could not find actor $targetActor');
        exit(1);
      }

      print('Found $targetActor at ${result.endpoint}');

      final remoteRef = RemoteActorRef(
        name: targetActor,
        endpoint: result.endpoint!,
        sender: zmqSender,
        serializer: serializer,
        localEndpoint: bindEndpoint,
        localActorName: 'dart_ping',
      );
      pinger.setRemoteTarget(remoteRef);
    } else {
      print('Error: Must specify either --target or --registry with --target-actor');
      printUsage();
      exit(1);
    }

    // Start pinger after a short delay to allow setup
    Future.delayed(Duration(milliseconds: 100), () {
      pinger.start();
    });
  } else if (mode == 'ponger') {
    print('Bind endpoint: $bindEndpoint');

    // Create ponger
    manager.spawn(DartPonger('dart_pong'));

    // Set up receiver
    final receiver = ZmqReceiver(
      endpoint: bindEndpoint,
      manager: manager,
      serializer: serializer,
    );
    await receiver.start();

    // Register with registry if specified
    if (registryEndpoint != null) {
      print('Registering with registry: $registryEndpoint');

      final registry = GlobalRegistryClient(registryEndpoint);
      registry.connect();

      await registry.registerManager(
        managerId: 'dart_manager',
        managerEndpoint: bindEndpoint,
        actorNames: ['dart_pong'],
      );
    }

    print('Ponger ready, waiting for pings...');
  }

  // Run the event loop
  await manager.run();

  // Cleanup
  zmqSender.close();
  print('\n=== Done ===');
}

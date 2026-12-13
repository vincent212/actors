/// Local ping-pong example demonstrating basic actor communication.
///
/// Run with: dart run example/ping_pong.dart
/// (After running: dart run build_runner build)
library;

import 'package:m2_actors/m2_actors.dart';

part 'ping_pong.g.dart';

/// Ping actor that initiates the ping-pong exchange.
@ActorHandlers()
class PingActor extends Actor with _$PingActorHandlers {
  final ActorRef pongRef;
  final int maxPings;
  int _sentPings = 0;

  PingActor(String name, this.pongRef, this.maxPings) : super(name);

  @override
  void init() {
    print('[$name] Starting, will send $maxPings pings');
    // Send first ping
    send(pongRef, PingMessage(_sentPings + 1, name));
    _sentPings++;
  }

  @Handler()
  void onPongMessage(PongMessage msg) {
    print('[$name] Received pong #${msg.count} from ${msg.sender}');

    if (_sentPings < maxPings) {
      send(pongRef, PingMessage(_sentPings + 1, name));
      _sentPings++;
    } else {
      print('[$name] Done! Stopping manager.');
      manager?.stop();
    }
  }
}

/// Pong actor that responds to pings with pongs.
@ActorHandlers()
class PongActor extends Actor with _$PongActorHandlers {
  PongActor(String name) : super(name);

  @Handler()
  void onPingMessage(PingMessage msg) {
    print('[$name] Received ping #${msg.count} from ${msg.sender}');
    reply(PongMessage(msg.count, name));
  }
}

void main() async {
  print('=== Dart Actors: Local Ping-Pong Example ===\n');

  // Create manager
  final manager = Manager();

  // Create and spawn actors
  final pongRef = manager.spawn(PongActor('pong'));
  manager.spawn(PingActor('ping', pongRef, 5));

  // Run the event loop
  await manager.run();

  print('\n=== Done ===');
}

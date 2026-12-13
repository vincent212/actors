// GENERATED CODE - DO NOT MODIFY BY HAND

part of 'ping_pong.dart';

// **************************************************************************
// ActorHandlersGenerator
// **************************************************************************

mixin _$PingActorHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is PongMessage) {
      (this as PingActor).onPongMessage(msg);
      return;
    }
  }
}

mixin _$PongActorHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      (this as PongActor).onPingMessage(msg);
      return;
    }
  }
}

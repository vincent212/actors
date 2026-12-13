// GENERATED CODE - DO NOT MODIFY BY HAND

part of 'cross_language_ping_pong.dart';

// **************************************************************************
// ActorHandlersGenerator
// **************************************************************************

mixin _$DartPingerHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is PongMessage) {
      (this as DartPinger).onPongMessage(msg);
      return;
    }
  }
}

mixin _$DartPongerHandlers on Actor {
  @override
  void receive(Message msg) {
    if (msg is PingMessage) {
      (this as DartPonger).onPingMessage(msg);
      return;
    }
  }
}

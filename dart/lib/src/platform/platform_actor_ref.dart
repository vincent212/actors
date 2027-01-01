import 'dart:async';
import '../core/actor_ref.dart';
import '../core/message.dart';
import 'platform_channel_transport.dart';

/// ActorRef for Swift actors accessed via Platform Channels.
///
/// Messages sent through this ref are routed to Swift via the platform channel.
class PlatformActorRef implements ActorRef {
  @override
  final String name;

  /// The platform channel transport.
  final PlatformChannelTransport _transport;

  /// The local actor name sending messages.
  final String _localActorName;

  /// Creates a platform actor ref.
  ///
  /// [name] is the Swift actor's name.
  /// [transport] is the platform channel transport.
  /// [localActorName] is the Dart actor sending messages.
  PlatformActorRef(this.name, this._transport, this._localActorName);

  @override
  void send(Message msg, [ActorRef? sender]) {
    final senderName = sender?.name ?? _localActorName;
    _transport.sendMessage(
      senderActor: senderName,
      receiver: name,
      message: msg,
    );
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) async {
    // Platform channel fastSend is not supported - use regular send
    // For request/reply patterns, use explicit reply messages
    send(msg, sender);
    return null;
  }

  @override
  String toString() => 'PlatformActorRef($name)';
}

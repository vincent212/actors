import 'dart:async';

import '../core/actor_ref.dart';
import '../core/message.dart';
import '../local/envelope.dart';
import 'json_serializer.dart';
import 'zmq_sender.dart';

/// ActorRef for actors in another process.
///
/// Uses ZMQ PUSH socket and JSON serialization to send messages
/// to remote actors.
class RemoteActorRef implements ActorRef, TraceableActorRef {
  @override
  final String name;

  /// The remote endpoint (e.g., "tcp://localhost:6001").
  final String endpoint;

  /// The ZMQ sender.
  final ZmqSender sender;

  /// The JSON serializer.
  final JsonSerializer serializer;

  /// The local endpoint for replies.
  final String localEndpoint;

  /// The local actor name for replies.
  final String localActorName;

  /// Creates a remote actor reference.
  RemoteActorRef({
    required this.name,
    required this.endpoint,
    required this.sender,
    required this.serializer,
    required this.localEndpoint,
    required this.localActorName,
  });

  @override
  void send(Message msg, [ActorRef? senderRef]) {
    sendTraced(msg, senderRef);
  }

  /// Sends with `traceparent` and `sent_at_ms` in the wire envelope.
  @override
  void sendTraced(Message msg, ActorRef? senderRef,
      {String? traceparent, int? sentAtEpochMillis}) {
    final senderName = senderRef?.name ?? localActorName;

    final data = serializer.serialize(
      senderActor: senderName,
      senderEndpoint: localEndpoint,
      receiver: name,
      message: msg,
      sentAtEpochMillis: sentAtEpochMillis,
      traceparent: traceparent,
    );

    sender.send(endpoint, data);
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? senderRef]) async {
    // Remote fast_send is not supported in the same way as local.
    // For request/response patterns, the caller should set up a handler
    // for the response message type.
    throw UnsupportedError(
      'Remote fast_send is not supported. Use send() and handle replies asynchronously.',
    );
  }
}

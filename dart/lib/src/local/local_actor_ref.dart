import 'dart:async';
import '../core/actor_ref.dart';
import '../core/message.dart';
import 'envelope.dart';

/// ActorRef for actors in the same process.
///
/// Uses a StreamController as the message queue.
class LocalActorRef implements ActorRef, TraceableActorRef {
  @override
  final String name;

  /// The message queue for this actor.
  final StreamController<Envelope> _queue;

  /// Stream of incoming messages for the actor to process.
  Stream<Envelope> get messages => _queue.stream;

  LocalActorRef(this.name) : _queue = StreamController<Envelope>();

  @override
  void send(Message msg, [ActorRef? sender]) {
    _queue.add(Envelope(msg, sender: sender));
  }

  @override
  void sendTraced(Message msg, ActorRef? sender,
      {String? traceparent, int? sentAtEpochMillis}) {
    _queue.add(Envelope(msg,
        sender: sender,
        traceparent: traceparent,
        sentAtEpochMillis: sentAtEpochMillis));
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) async {
    final completer = Completer<Message?>();
    _queue.add(Envelope(msg, sender: sender, replyCompleter: completer));
    return completer.future;
  }

  /// Sends a reply for a fast_send message.
  void completeReply(Envelope envelope, Message? reply) {
    if (envelope.replyCompleter != null) {
      envelope.replyCompleter!.complete(reply);
    }
  }

  /// Closes the message queue.
  void close() {
    _queue.close();
  }
}

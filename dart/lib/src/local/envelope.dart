import 'dart:async';
import '../core/actor_ref.dart';
import '../core/message.dart';

final Stopwatch _monotonic = Stopwatch()..start();

/// Monotonic clock in nanoseconds (microsecond resolution), for measuring
/// mailbox wait within one isolate/process. Not comparable across processes.
int monotonicNanos() => _monotonic.elapsedMicroseconds * 1000;

/// Metadata recorded when a message is sent/enqueued.
///
/// A handler reads it for the message it is processing via
/// [Actor.currentEnvelope].
abstract interface class EnvelopeMetadata {
  /// [monotonicNanos] at enqueue. Use for mailbox wait; same process only.
  int get sentAtNanos;

  /// Wall-clock send time (ms since epoch), for logs. For messages that came
  /// over ZMQ this is the remote sender's `sent_at_ms` when present.
  int get sentAtEpochMillis;

  /// W3C Trace Context `traceparent` header value, or null.
  String? get traceparent;
}

/// An [ActorRef] that can carry a traceparent (and optionally a known
/// wall-clock send time) with a send. Used by [Manager.route] to propagate
/// trace context without changing [ActorRef.send].
abstract interface class TraceableActorRef {
  void sendTraced(Message msg, ActorRef? sender,
      {String? traceparent, int? sentAtEpochMillis});
}

/// Envelope wrapping a message with sender information.
///
/// The envelope contains the message payload, the sender reference,
/// and optionally a completer for synchronous (fast_send) communication.
class Envelope implements EnvelopeMetadata {
  /// The message payload.
  final Message message;

  /// Reference to the sender, for replies.
  final ActorRef? sender;

  /// Completer for fast_send (synchronous) messages.
  final Completer<Message?>? replyCompleter;

  @override
  final int sentAtNanos;

  @override
  final int sentAtEpochMillis;

  @override
  final String? traceparent;

  Envelope(this.message,
      {this.sender,
      this.replyCompleter,
      this.traceparent,
      int? sentAtNanos,
      int? sentAtEpochMillis})
      : sentAtNanos = sentAtNanos ?? monotonicNanos(),
        sentAtEpochMillis =
            sentAtEpochMillis ?? DateTime.now().millisecondsSinceEpoch;

  /// Whether this is a synchronous (fast_send) message.
  bool get isFastSend => replyCompleter != null;
}

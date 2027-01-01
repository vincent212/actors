import 'dart:async';
import '../core/actor_ref.dart';
import '../core/message.dart';

/// Envelope wrapping a message with sender information.
///
/// The envelope contains the message payload, the sender reference,
/// and optionally a completer for synchronous (fast_send) communication.
class Envelope {
  /// The message payload.
  final Message message;

  /// Reference to the sender, for replies.
  final ActorRef? sender;

  /// Completer for fast_send (synchronous) messages.
  final Completer<Message?>? replyCompleter;

  Envelope(this.message, {this.sender, this.replyCompleter});

  /// Whether this is a synchronous (fast_send) message.
  bool get isFastSend => replyCompleter != null;
}

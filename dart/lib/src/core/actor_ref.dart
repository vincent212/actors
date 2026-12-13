import 'dart:async';
import 'message.dart';

/// Reference to an actor for sending messages.
///
/// ActorRef is the address/mailbox for an actor. Use it to send messages
/// without needing direct access to the actor instance.
abstract class ActorRef {
  /// The actor's name.
  String get name;

  /// Sends a message asynchronously (fire-and-forget).
  ///
  /// The message is queued and processed later by the receiver's thread.
  void send(Message msg, [ActorRef? sender]);

  /// Sends a message and waits for a reply (RPC-style).
  ///
  /// Returns the reply message, or null if no reply was sent.
  Future<Message?> fastSend(Message msg, [ActorRef? sender]);
}

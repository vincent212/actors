import 'dart:convert';
import '../core/message.dart';
import 'message_factory.dart';

/// Result of deserializing a message from the wire format.
class DeserializedMessage {
  /// The deserialized message.
  final Message message;

  /// Name of the sender actor.
  final String senderActor;

  /// ZMQ endpoint of the sender.
  final String senderEndpoint;

  /// Name of the receiver actor.
  final String receiver;

  DeserializedMessage({
    required this.message,
    required this.senderActor,
    required this.senderEndpoint,
    required this.receiver,
  });
}

/// Serializes and deserializes messages for cross-language communication.
///
/// Uses the JSON wire format compatible with C++, Java, Python, and Rust
/// implementations:
///
/// ```json
/// {
///   "sender_actor": "dart_ping",
///   "sender_endpoint": "tcp://localhost:6000",
///   "receiver": "remote_pong",
///   "message_type": "PingMessage",
///   "message": { ... }
/// }
/// ```
class JsonSerializer {
  /// Factory for creating messages.
  final MessageFactory factory;

  /// Creates a serializer with the given message factory.
  JsonSerializer(this.factory);

  /// Serializes a message to bytes for sending via ZMQ.
  List<int> serialize({
    required String senderActor,
    required String senderEndpoint,
    required String receiver,
    required Message message,
  }) {
    final envelope = {
      'sender_actor': senderActor,
      'sender_endpoint': senderEndpoint,
      'receiver': receiver,
      'message_type': message.messageType,
      'message': message.toMap(),
    };
    return utf8.encode(jsonEncode(envelope));
  }

  /// Deserializes a message from bytes received via ZMQ.
  DeserializedMessage deserialize(List<int> data) {
    final json = jsonDecode(utf8.decode(data)) as Map<String, dynamic>;

    final senderActor = json['sender_actor'] as String;
    final senderEndpoint = json['sender_endpoint'] as String;
    final receiver = json['receiver'] as String;
    final messageType = json['message_type'] as String;
    final messageData = json['message'] as Map<String, dynamic>;

    final message = factory.create(messageType, messageData);

    return DeserializedMessage(
      message: message,
      senderActor: senderActor,
      senderEndpoint: senderEndpoint,
      receiver: receiver,
    );
  }
}

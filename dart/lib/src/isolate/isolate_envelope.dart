import 'dart:isolate';
import '../core/message.dart';
import '../remote/message_factory.dart';

/// Envelope for cross-isolate message passing.
///
/// Must be serializable for SendPort.send().
class IsolateEnvelope {
  /// The message payload (as serializable map).
  final Map<String, dynamic> messageData;

  /// Message type for deserialization.
  final String messageType;

  /// Sender actor name (for replies).
  final String? senderName;

  /// Sender's SendPort (for direct reply).
  final SendPort? senderPort;

  /// Request ID for fastSend correlation.
  final int? requestId;

  /// Reply port for fastSend responses.
  final SendPort? replyPort;

  IsolateEnvelope({
    required Message message,
    this.senderName,
    this.senderPort,
    this.requestId,
    this.replyPort,
  })  : messageData = message.toMap(),
        messageType = message.runtimeType.toString();

  IsolateEnvelope._fromParts({
    required this.messageData,
    required this.messageType,
    this.senderName,
    this.senderPort,
    this.requestId,
    this.replyPort,
  });

  /// Converts to a SendPort-compatible format.
  List<dynamic> toSendable() {
    return [
      messageType,
      messageData,
      senderName,
      senderPort,
      requestId,
      replyPort,
    ];
  }

  /// Reconstructs from SendPort data.
  static IsolateEnvelope fromSendable(List<dynamic> data) {
    return IsolateEnvelope._fromParts(
      messageType: data[0] as String,
      messageData: Map<String, dynamic>.from(data[1] as Map),
      senderName: data[2] as String?,
      senderPort: data[3] as SendPort?,
      requestId: data[4] as int?,
      replyPort: data[5] as SendPort?,
    );
  }

  /// Deserializes the message using MessageFactory.
  Message toMessage(MessageFactory factory) {
    // Extract type from messageData or use messageType
    final type = messageData['type'] as String? ?? messageType;
    return factory.create(type, messageData);
  }

  /// Whether this is a fastSend request expecting a reply.
  bool get expectsReply => replyPort != null && requestId != null;
}

/// Reply envelope for fastSend responses.
class IsolateReply {
  final int requestId;
  final Message? reply;
  final Object? error;

  IsolateReply(this.requestId, this.reply, [this.error]);

  List<dynamic> toSendable() {
    return [
      requestId,
      reply?.toMap(),
      reply?.runtimeType.toString(),
      error?.toString(),
    ];
  }

  static IsolateReply fromSendable(List<dynamic> data, MessageFactory factory) {
    final requestId = data[0] as int;
    final replyData = data[1] as Map<String, dynamic>?;
    final replyType = data[2] as String?;
    final errorStr = data[3] as String?;

    Message? reply;
    if (replyData != null && replyType != null) {
      reply = factory.create(replyType, replyData);
    }

    return IsolateReply(
      requestId,
      reply,
      errorStr != null ? StateError(errorStr) : null,
    );
  }
}

/// Base class for all messages in the actor framework.
///
/// Messages must implement serialization methods for cross-language
/// communication via JSON.
abstract class Message {
  /// Returns the message type name used in the JSON wire format.
  ///
  /// This must match across all language implementations.
  String get messageType;

  /// Serializes the message to a Map for JSON encoding.
  Map<String, dynamic> toMap();
}

/// Built-in message types used by the framework.

/// Start message sent to actors when the manager starts.
class StartMessage extends Message {
  @override
  String get messageType => 'StartMessage';

  @override
  Map<String, dynamic> toMap() => {};

  static StartMessage fromMap(Map<String, dynamic> data) => StartMessage();
}

/// Shutdown message sent to actors when the manager stops.
class ShutdownMessage extends Message {
  @override
  String get messageType => 'ShutdownMessage';

  @override
  Map<String, dynamic> toMap() => {};

  static ShutdownMessage fromMap(Map<String, dynamic> data) => ShutdownMessage();
}

/// Ping message for testing connectivity.
class PingMessage extends Message {
  final int count;
  final String sender;

  PingMessage(this.count, this.sender);

  @override
  String get messageType => 'PingMessage';

  @override
  Map<String, dynamic> toMap() => {
        'count': count,
        'sender': sender,
      };

  static PingMessage fromMap(Map<String, dynamic> data) {
    return PingMessage(
      (data['count'] as num).toInt(),
      data['sender'] as String,
    );
  }
}

/// Pong message for testing connectivity.
class PongMessage extends Message {
  final int count;
  final String sender;

  PongMessage(this.count, this.sender);

  @override
  String get messageType => 'PongMessage';

  @override
  Map<String, dynamic> toMap() => {
        'count': count,
        'sender': sender,
      };

  static PongMessage fromMap(Map<String, dynamic> data) {
    return PongMessage(
      (data['count'] as num).toInt(),
      data['sender'] as String,
    );
  }
}

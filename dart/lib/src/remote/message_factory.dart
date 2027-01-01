import '../core/message.dart';

/// Factory for creating messages from their serialized form.
///
/// Register message types before deserializing:
/// ```dart
/// factory.register('PingMessage', PingMessage.fromMap);
/// factory.register('PongMessage', PongMessage.fromMap);
/// ```
class MessageFactory {
  /// Map of message type names to their fromMap constructors.
  final Map<String, Message Function(Map<String, dynamic>)> _factories = {};

  /// Creates a MessageFactory with built-in message types registered.
  MessageFactory() {
    // Register built-in types
    register('StartMessage', StartMessage.fromMap);
    register('ShutdownMessage', ShutdownMessage.fromMap);
    register('PingMessage', PingMessage.fromMap);
    register('PongMessage', PongMessage.fromMap);
  }

  /// Registers a message type.
  ///
  /// [messageType] - The type name used in the JSON wire format.
  /// [fromMap] - Factory function to create the message from a Map.
  void register(
      String messageType, Message Function(Map<String, dynamic>) fromMap) {
    _factories[messageType] = fromMap;
  }

  /// Creates a message from its type name and data.
  ///
  /// Throws [ArgumentError] if the message type is not registered.
  Message create(String messageType, Map<String, dynamic> data) {
    final factory = _factories[messageType];
    if (factory == null) {
      throw ArgumentError('Unknown message type: $messageType');
    }
    return factory(data);
  }

  /// Returns whether a message type is registered.
  bool hasType(String messageType) => _factories.containsKey(messageType);
}

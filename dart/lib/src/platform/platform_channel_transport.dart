import 'dart:async';
import 'dart:convert';
import 'package:flutter/services.dart';
import '../core/message.dart';

/// Callback type for handling incoming messages from native.
typedef MessageCallback = void Function(
  String senderActor,
  String senderEndpoint,
  String receiver,
  Message message,
);

/// Platform channel transport for Dart <-> Swift communication.
///
/// Uses Flutter MethodChannel for bidirectional message passing.
class PlatformChannelTransport {
  /// The method channel for communication.
  static const MethodChannel _channel = MethodChannel('m2_actors');

  /// Event channel for incoming messages from Swift.
  static const EventChannel _eventChannel = EventChannel('m2_actors/events');

  /// Callback for incoming messages.
  MessageCallback? _onMessage;

  /// Message factory for deserializing messages.
  final Message? Function(String type, Map<String, dynamic> data) _factory;

  /// Stream subscription for event channel.
  StreamSubscription<dynamic>? _subscription;

  /// Whether transport is initialized.
  bool _initialized = false;

  /// Creates a platform channel transport.
  ///
  /// [factory] is used to create Message instances from type name and data.
  PlatformChannelTransport(this._factory);

  /// Initialize the transport and start listening for messages.
  Future<void> initialize() async {
    if (_initialized) return;
    _initialized = true;

    // Set up method call handler for incoming messages
    _channel.setMethodCallHandler(_handleMethodCall);

    // Listen to event channel for messages from Swift
    _subscription = _eventChannel
        .receiveBroadcastStream()
        .listen(_handleEventMessage);
  }

  /// Dispose the transport.
  void dispose() {
    _subscription?.cancel();
    _subscription = null;
    _initialized = false;
  }

  /// Set the callback for incoming messages.
  void setMessageCallback(MessageCallback callback) {
    _onMessage = callback;
  }

  /// Send a message to a Swift actor.
  Future<void> sendMessage({
    required String senderActor,
    required String receiver,
    required Message message,
  }) async {
    final envelope = {
      'sender_actor': senderActor,
      'sender_endpoint': 'platform://local',
      'receiver': receiver,
      'message_type': message.messageType,
      'message': message.toMap(),
    };

    await _channel.invokeMethod('sendMessage', {
      'data': json.encode(envelope),
    });
  }

  /// Register a Swift actor with the Dart registry.
  Future<void> registerSwiftActor(String name) async {
    await _channel.invokeMethod('registerActor', {'name': name});
  }

  /// Unregister a Swift actor from the Dart registry.
  Future<void> unregisterSwiftActor(String name) async {
    await _channel.invokeMethod('unregisterActor', {'name': name});
  }

  /// Handle method calls from Swift.
  Future<dynamic> _handleMethodCall(MethodCall call) async {
    switch (call.method) {
      case 'onMessage':
        _handleIncomingMessage(call.arguments as Map);
        return null;
      case 'registerActor':
        // Swift actor registering itself - handled by registry
        // Arguments: {'name': actorName}
        return null;
      default:
        throw PlatformException(
          code: 'UNSUPPORTED_METHOD',
          message: 'Method ${call.method} not supported',
        );
    }
  }

  /// Handle messages from event channel.
  void _handleEventMessage(dynamic event) {
    if (event is Map) {
      _handleIncomingMessage(event);
    } else if (event is String) {
      final decoded = json.decode(event) as Map<String, dynamic>;
      _handleIncomingMessage(decoded);
    }
  }

  /// Parse and dispatch an incoming message.
  void _handleIncomingMessage(Map<dynamic, dynamic> data) {
    final callback = _onMessage;
    if (callback == null) return;

    try {
      final senderActor = data['sender_actor'] as String;
      final senderEndpoint = data['sender_endpoint'] as String;
      final receiver = data['receiver'] as String;
      final messageType = data['message_type'] as String;
      final messageData = Map<String, dynamic>.from(data['message'] as Map);

      final message = _factory(messageType, messageData);
      if (message != null) {
        callback(senderActor, senderEndpoint, receiver, message);
      }
    } catch (e) {
      print('Error handling platform message: $e');
    }
  }
}

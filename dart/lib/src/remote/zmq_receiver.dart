import 'dart:async';
import 'dart:ffi';
import 'dart:isolate';

import '../core/message.dart';
import '../local/manager.dart';
import 'json_serializer.dart';

/// ZeroMQ PULL socket receiver for incoming messages.
///
/// Binds to an endpoint and receives messages, deserializes them,
/// and routes them to the appropriate actor via the Manager.
class ZmqReceiver {
  /// The endpoint to bind to.
  final String endpoint;

  /// The manager to route messages to.
  final Manager manager;

  /// The serializer for deserializing messages.
  final JsonSerializer serializer;

  /// ZMQ context pointer.
  Pointer<Void>? _context;

  /// ZMQ PULL socket.
  Pointer<Void>? _socket;

  /// Whether the receiver is running.
  bool _running = false;

  /// The receive isolate (for background processing).
  Isolate? _isolate;

  /// Creates a receiver.
  ZmqReceiver({
    required this.endpoint,
    required this.manager,
    required this.serializer,
  });

  /// Starts receiving messages.
  ///
  /// This runs in a background isolate to avoid blocking the main event loop.
  Future<void> start() async {
    if (_running) return;
    _running = true;

    // In a real implementation:
    // 1. Create ZMQ context
    // 2. Create PULL socket
    // 3. Bind to endpoint
    // 4. Start receive loop in isolate

    // For now, we just mark as running
  }

  /// Stops receiving messages.
  void stop() {
    _running = false;

    if (_socket != null) {
      // zmq_close(_socket)
      _socket = null;
    }

    if (_context != null) {
      // zmq_ctx_destroy(_context)
      _context = null;
    }

    _isolate?.kill();
    _isolate = null;
  }

  /// The receive loop (runs in isolate).
  void _receiveLoop() {
    while (_running) {
      // In a real implementation:
      // 1. zmq_msg_recv to receive data
      // 2. Deserialize message
      // 3. Route to manager

      // final data = _receive();
      // final dm = serializer.deserialize(data);
      // final actorRef = manager.getActor(dm.receiver);
      // if (actorRef is TraceableActorRef) {
      //   actorRef.sendTraced(dm.message, RemoteActorRef(...),
      //       traceparent: dm.traceparent,
      //       sentAtEpochMillis: dm.sentAtEpochMillis);
      // }
    }
  }
}

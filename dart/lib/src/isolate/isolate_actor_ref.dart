import 'dart:async';
import 'dart:isolate';
import '../core/actor_ref.dart';
import '../core/message.dart';
import 'isolate_envelope.dart';

/// ActorRef for actors running in separate isolates.
///
/// Wraps a SendPort for cross-isolate communication.
class IsolateActorRef implements ActorRef {
  @override
  final String name;

  /// SendPort to the actor's isolate.
  final SendPort _sendPort;

  /// Pending fastSend completers by request ID.
  final Map<int, Completer<Message?>> _pendingReplies = {};

  /// Counter for generating unique request IDs.
  int _nextRequestId = 0;

  /// ReceivePort for getting replies (lazily created).
  ReceivePort? _replyPort;

  IsolateActorRef(this.name, this._sendPort);

  /// Initializes the reply port for fastSend.
  void _ensureReplyPort() {
    if (_replyPort != null) return;

    _replyPort = ReceivePort();
    _replyPort!.listen((dynamic data) {
      if (data is IsolateReply) {
        final completer = _pendingReplies.remove(data.requestId);
        if (completer != null && !completer.isCompleted) {
          if (data.error != null) {
            completer.completeError(data.error!);
          } else {
            completer.complete(data.reply);
          }
        }
      }
    });
  }

  @override
  void send(Message msg, [ActorRef? sender]) {
    final envelope = IsolateEnvelope(
      message: msg,
      senderName: sender?.name,
      senderPort: null,
      requestId: null,
      replyPort: null,
    );
    _sendPort.send(envelope.toSendable());
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) {
    _ensureReplyPort();

    final requestId = _nextRequestId++;
    final completer = Completer<Message?>();
    _pendingReplies[requestId] = completer;

    final envelope = IsolateEnvelope(
      message: msg,
      senderName: sender?.name,
      senderPort: null,
      requestId: requestId,
      replyPort: _replyPort!.sendPort,
    );
    _sendPort.send(envelope.toSendable());

    return completer.future;
  }

  /// Closes the reply port.
  void close() {
    _replyPort?.close();
    _replyPort = null;

    // Complete any pending requests with error
    for (final completer in _pendingReplies.values) {
      if (!completer.isCompleted) {
        completer.completeError(StateError('IsolateActorRef closed'));
      }
    }
    _pendingReplies.clear();
  }
}

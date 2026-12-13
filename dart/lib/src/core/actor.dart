import 'dart:async';
import 'actor_ref.dart';
import 'message.dart';
import '../local/envelope.dart';
import '../local/manager.dart';
import '../registry/isolate_registry_proxy.dart';

/// Base class for all actors.
///
/// Actors are independent entities that process messages sequentially.
/// Each actor has its own message queue and processes one message at a time.
///
/// To create an actor, extend this class and use the [@ActorHandlers] and
/// [@Handler] annotations to define message handlers:
///
/// ```dart
/// part 'my_actor.g.dart';
///
/// @ActorHandlers()
/// class MyActor extends Actor with _$MyActorHandlers {
///   MyActor(String name) : super(name);
///
///   @Handler()
///   void onPingMessage(PingMessage msg) {
///     print('Got ping!');
///     reply(PongMessage(msg.count, name));
///   }
/// }
/// ```
abstract class Actor {
  /// The actor's unique name within its manager.
  final String name;

  /// The manager this actor belongs to.
  Manager? _manager;

  /// Registry proxy for cross-isolate actor lookups (only set in isolate actors).
  IsolateRegistryProxy? _registryProxy;

  /// Reference to the actor that sent the current message being processed.
  ActorRef? _currentSender;

  /// Completer for fastSend replies (set by Manager during fastSend processing).
  Completer<Message?>? _fastSendCompleter;

  /// Envelope metadata of the message currently being processed.
  EnvelopeMetadata? _currentEnvelope;

  /// [monotonicNanos] when the current message was dequeued.
  int _dequeuedAtNanos = 0;

  /// Explicit traceparent for sends during the current handler.
  String? _outgoingTraceparent;

  /// Creates an actor with the given name.
  Actor(this.name);

  /// Metadata (sentAtNanos, sentAtEpochMillis, traceparent) of the message
  /// currently being processed, or null outside a handler.
  EnvelopeMetadata? get currentEnvelope => _currentEnvelope;

  /// Nanoseconds the current message waited in the queue, or -1 outside a
  /// handler. Microsecond resolution.
  int get currentMailboxWaitNanos {
    final env = _currentEnvelope;
    if (env == null) return -1;
    return _dequeuedAtNanos - env.sentAtNanos;
  }

  /// Sets the traceparent attached to messages this actor sends for the rest
  /// of the current handler (e.g. after starting a child span). Cleared when
  /// the handler returns. Pass null to fall back to the inherited value.
  void setOutgoingTraceparent(String? traceparent) {
    _outgoingTraceparent = traceparent;
  }

  /// Traceparent attached to outgoing sends: the explicit value from
  /// [setOutgoingTraceparent], else the current message's traceparent, else null.
  String? get outgoingTraceparent =>
      _outgoingTraceparent ?? _currentEnvelope?.traceparent;

  /// Marks the start of processing a message. Called by Manager.
  void beginEnvelope(EnvelopeMetadata env) {
    _dequeuedAtNanos = monotonicNanos();
    _currentEnvelope = env;
    _outgoingTraceparent = null;
  }

  /// Marks the end of processing a message. Called by Manager.
  void endEnvelope() {
    _currentEnvelope = null;
    _outgoingTraceparent = null;
  }

  /// Returns the manager this actor belongs to.
  Manager? get manager => _manager;

  /// Sets the manager for this actor. Called by [Manager.spawn].
  set manager(Manager? m) => _manager = m;

  /// Returns the registry proxy for cross-isolate lookups.
  ///
  /// Only set for actors running in worker isolates. Use this to look up
  /// and send messages to actors in other isolates, Manager actors, or Swift actors.
  IsolateRegistryProxy? get registryProxy => _registryProxy;

  /// Sets the registry proxy for this actor. Called by IsolateActor._runActorInIsolate.
  set registryProxy(IsolateRegistryProxy? proxy) => _registryProxy = proxy;

  /// Returns the full actor ID (group.actor format) if in coordinated mode.
  String get fullId {
    if (_manager != null && _manager!.groupId != null) {
      return '${_manager!.groupId}.$name';
    }
    return name;
  }

  /// Reference to the sender of the current message being processed.
  ///
  /// Use this to reply to the sender or store for later communication.
  ActorRef? get senderRef => _currentSender;

  /// Sets the sender reference for the current message.
  /// Used by Manager for synchronous message processing.
  set senderRef(ActorRef? sender) => _currentSender = sender;

  /// Sets the fastSend completer for the current message.
  /// Used by Manager during fastSend message processing.
  void setFastSendCompleter(Completer<Message?> completer) {
    _fastSendCompleter = completer;
  }

  /// Clears the fastSend completer after message processing.
  void clearFastSendCompleter() {
    _fastSendCompleter = null;
  }

  /// Called when the actor is spawned, before processing any messages.
  void init() {}

  /// Called when the actor is stopped.
  void shutdown() {}

  /// Processes a message by dispatching to the appropriate handler.
  ///
  /// This method is overridden by the generated mixin to dispatch
  /// to the correct handler based on message type.
  /// Returns [FutureOr<void>] so async handlers are awaited by the
  /// processing loop, ensuring sequential message processing.
  FutureOr<void> receive(Message msg) {
    // Default implementation does nothing.
    // Generated mixin will override this.
  }

  /// Internal method to process a message with sender context.
  ///
  /// Awaits [receive] so async handlers complete before the next message
  /// is pulled from the queue — mirrors Java's blocking runLoop.
  ///
  /// [completer] is provided for fastSend messages - if the actor calls
  /// reply(), it will complete this completer instead of routing normally.
  Future<void> processMessage(Message msg, ActorRef? sender, [Completer<Message?>? completer]) async {
    _currentSender = sender;
    _fastSendCompleter = completer;
    try {
      await receive(msg);
    } finally {
      _currentSender = null;
      _fastSendCompleter = null;
    }
  }

  /// Sends a message to another actor.
  void send(ActorRef target, Message msg) {
    if (_manager == null) {
      throw StateError('Actor not registered with a manager');
    }
    _manager!.route(this, target, msg);
  }

  /// Replies to the sender of the current message.
  ///
  /// If the current message was sent via fastSend(), this completes the
  /// caller's Future with the reply message instead of routing it normally.
  /// If the message was sent via send() (fire-and-forget), the reply is
  /// silently discarded since there's no one waiting for it.
  void reply(Message msg) {
    // If this is a fastSend, complete the completer directly
    // (no sender reference needed for fastSend - reply goes to the caller)
    if (_fastSendCompleter != null && !_fastSendCompleter!.isCompleted) {
      _fastSendCompleter!.complete(msg);
      return;
    }

    // For fire-and-forget send(), silently discard the reply
    // This allows handlers to call reply() unconditionally without checking
    // whether the message was sent via send() or fastSend()
    if (_currentSender == null) {
      return;
    }

    // Route reply to sender
    send(_currentSender!, msg);
  }
}

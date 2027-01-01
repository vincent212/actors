import 'dart:async';
import 'dart:collection';
import '../core/actor.dart';
import '../core/actor_ref.dart';
import '../core/message.dart';
import 'envelope.dart';

/// Envelope for Manager message routing.
class ManagerEnvelope implements EnvelopeMetadata {
  /// Target actor name.
  final String destination;

  /// The message payload.
  final Message message;

  /// Reference to the sender, for replies.
  final ActorRef? senderRef;

  /// Completer for fastSend replies.
  final Completer<Message?>? replyCompleter;

  @override
  final int sentAtNanos;

  @override
  final int sentAtEpochMillis;

  @override
  final String? traceparent;

  ManagerEnvelope(this.destination, this.message, this.senderRef, [this.replyCompleter])
      : sentAtNanos = monotonicNanos(),
        sentAtEpochMillis = DateTime.now().millisecondsSinceEpoch,
        traceparent = null;

  /// Creates an envelope carrying trace metadata. [sentAtEpochMillis]
  /// defaults to now; [sentAtNanos] is always taken at enqueue.
  ManagerEnvelope.traced(this.destination, this.message, this.senderRef,
      {this.replyCompleter, this.traceparent, int? sentAtEpochMillis})
      : sentAtNanos = monotonicNanos(),
        sentAtEpochMillis =
            sentAtEpochMillis ?? DateTime.now().millisecondsSinceEpoch;

  bool get isFastSend => replyCompleter != null;
}

/// ActorRef for Manager-owned actors.
///
/// Messages go directly to the Manager's pending queue.
class ManagerActorRef implements ActorRef, TraceableActorRef {
  @override
  final String name;

  final Manager _manager;

  ManagerActorRef(this.name, this._manager);

  @override
  void send(Message msg, [ActorRef? sender]) {
    _manager._enqueue(ManagerEnvelope(name, msg, sender));
  }

  @override
  void sendTraced(Message msg, ActorRef? sender,
      {String? traceparent, int? sentAtEpochMillis}) {
    _manager._enqueue(ManagerEnvelope.traced(name, msg, sender,
        traceparent: traceparent, sentAtEpochMillis: sentAtEpochMillis));
  }

  @override
  Future<Message?> fastSend(Message msg, [ActorRef? sender]) {
    final completer = Completer<Message?>();
    _manager._enqueue(ManagerEnvelope(name, msg, sender, completer));
    return completer.future;
  }
}

/// Manages actor lifecycle and message routing.
///
/// Uses a synchronous queue for deterministic message processing.
class Manager {
  /// Optional group ID for coordinated mode.
  final String? groupId;

  /// ZMQ endpoint for remote communication.
  final String? endpoint;

  /// Registered actors.
  final Map<String, Actor> _actors = {};

  /// Actor references by name.
  final Map<String, ManagerActorRef> _refs = {};

  /// Shared pending queue for all actors.
  final Queue<ManagerEnvelope> _pending = Queue();

  /// Whether the manager is running.
  bool _running = false;

  /// Completer to wake up the run loop when a message arrives.
  Completer<void>? _wakeUp;

  /// Whether actors have been initialized.
  bool _initialized = false;

  /// Creates a manager.
  Manager({this.endpoint, this.groupId});

  /// Whether the manager is currently running.
  bool get isRunning => _running;

  /// Spawns an actor and returns its reference.
  ActorRef spawn(Actor actor) {
    if (_actors.containsKey(actor.name)) {
      throw StateError('Actor with name "${actor.name}" already exists');
    }

    actor.manager = this;
    _actors[actor.name] = actor;

    final ref = ManagerActorRef(actor.name, this);
    _refs[actor.name] = ref;

    return ref;
  }

  /// Gets an actor reference by name.
  ActorRef? getActor(String name) => _refs[name];

  /// Routes a message from one actor to another.
  void route(Actor sender, ActorRef target, Message msg) {
    final senderRef = _refs[sender.name];
    if (target is TraceableActorRef) {
      (target as TraceableActorRef).sendTraced(msg, senderRef,
          traceparent: sender.outgoingTraceparent);
    } else {
      target.send(msg, senderRef);
    }
  }

  /// Internal: enqueue a message.
  void _enqueue(ManagerEnvelope envelope) {
    _pending.add(envelope);
    // Wake up the run loop if it's waiting
    if (_wakeUp != null && !_wakeUp!.isCompleted) {
      _wakeUp!.complete();
    }
  }

  /// Ensures actors are initialized.
  void _ensureInitialized() {
    if (_initialized) return;
    _initialized = true;

    for (final actor in _actors.values) {
      actor.init();
    }

    // Send Start message to all actors
    for (final name in _refs.keys) {
      _pending.add(ManagerEnvelope(name, StartMessage(), null));
    }
  }

  /// Dispatches a message to the appropriate actor (async, awaits handler).
  Future<void> _dispatch(ManagerEnvelope env) async {
    final actor = _actors[env.destination];
    if (actor == null) return;

    actor.senderRef = env.senderRef;
    actor.beginEnvelope(env);
    // Store completer for fastSend reply
    if (env.isFastSend) {
      actor.setFastSendCompleter(env.replyCompleter!);
    }
    try {
      // Await the handler (supports async handlers)
      await actor.receive(env.message);
      // Handle fastSend reply if handler didn't call reply()
      if (env.isFastSend && !env.replyCompleter!.isCompleted) {
        env.replyCompleter!.complete(null);
      }
    } catch (e) {
      print('Error processing message in ${actor.name}: $e');
      if (env.isFastSend && !env.replyCompleter!.isCompleted) {
        env.replyCompleter!.completeError(e);
      }
    } finally {
      actor.senderRef = null;
      actor.endEnvelope();
      if (env.isFastSend) {
        actor.clearFastSendCompleter();
      }
    }
  }

  /// Dispatches a message synchronously (for sync handlers only).
  void _dispatchSync(ManagerEnvelope env) {
    final actor = _actors[env.destination];
    if (actor == null) return;

    actor.senderRef = env.senderRef;
    actor.beginEnvelope(env);
    try {
      actor.receive(env.message);
    } finally {
      actor.senderRef = null;
      actor.endEnvelope();
    }
  }

  /// Processes one message synchronously (for testing with sync handlers).
  ///
  /// Returns true if a message was processed, false if queue is empty.
  /// Note: Does not await async handlers. Use [runOnceAsync] for async handlers.
  bool runOnce() {
    _ensureInitialized();

    if (_pending.isEmpty) {
      return false;
    }

    final env = _pending.removeFirst();
    _dispatchSync(env);
    return true;
  }

  /// Processes one message asynchronously (supports async handlers).
  ///
  /// Returns true if a message was processed, false if queue is empty.
  Future<bool> runOnceAsync() async {
    _ensureInitialized();

    if (_pending.isEmpty) {
      return false;
    }

    final env = _pending.removeFirst();
    await _dispatch(env);
    return true;
  }

  /// Processes up to [n] messages synchronously.
  ///
  /// Returns the number of messages actually processed.
  /// Note: Does not await async handlers. Use [runForAsync] for async handlers.
  int runFor(int n) {
    _ensureInitialized();

    int processed = 0;
    while (processed < n && _pending.isNotEmpty) {
      final env = _pending.removeFirst();
      _dispatchSync(env);
      processed++;
    }
    return processed;
  }

  /// Processes up to [n] messages asynchronously (supports async handlers).
  ///
  /// Returns the number of messages actually processed.
  Future<int> runForAsync(int n) async {
    _ensureInitialized();

    int processed = 0;
    while (processed < n && _pending.isNotEmpty) {
      final env = _pending.removeFirst();
      await _dispatch(env);
      processed++;
    }
    return processed;
  }

  /// Processes all pending messages synchronously.
  ///
  /// Returns the number of messages processed.
  int runUntilEmpty() {
    _ensureInitialized();

    int count = 0;
    while (_pending.isNotEmpty) {
      final env = _pending.removeFirst();
      _dispatchSync(env);
      count++;
    }
    return count;
  }

  /// Runs the manager's event loop until stopped.
  ///
  /// Processes messages continuously, awaiting async handlers.
  Future<void> run() async {
    _running = true;
    _ensureInitialized();

    while (_running) {
      // Process all available messages
      while (_pending.isNotEmpty && _running) {
        final env = _pending.removeFirst();
        await _dispatch(env);
      }

      // Block until a new message arrives (no busy-wait)
      if (_running && _pending.isEmpty) {
        _wakeUp = Completer<void>();
        await _wakeUp!.future;
      }
    }

    // Process remaining messages after stop
    while (_pending.isNotEmpty) {
      final env = _pending.removeFirst();
      await _dispatch(env);
    }
  }

  /// Stops the manager.
  void stop() {
    _running = false;

    // Wake up the run loop so it can exit
    if (_wakeUp != null && !_wakeUp!.isCompleted) {
      _wakeUp!.complete();
    }

    // Send Shutdown message to all actors
    for (final name in _refs.keys) {
      _pending.add(ManagerEnvelope(name, ShutdownMessage(), null));
    }

    // Call shutdown on all actors
    for (final actor in _actors.values) {
      actor.shutdown();
    }
  }
}

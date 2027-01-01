import 'dart:async';
import 'dart:isolate';
import '../core/actor_ref.dart';
import '../registry/global_registry_client.dart';
import '../registry/lookup_result.dart';
import 'isolate_actor_ref.dart';

/// Registry for actors within a single Dart process.
///
/// Manages SendPort exchange between isolates. This is unique to Dart
/// because isolates don't share memory (unlike threads in C++/Java/Rust).
///
/// ## Two-Level Lookup
///
/// 1. **Local**: Check this registry for actors in the same Dart process
/// 2. **Global**: Optionally fall back to GlobalRegistry for cross-process actors
///
/// ## Example
///
/// ```dart
/// final registry = LocalRegistry(
///   globalRegistry: GlobalRegistryClient('tcp://localhost:5555'),
///   fallbackToGlobal: true,
/// );
///
/// // Register a local actor
/// registry.register('myActor', actorSendPort);
///
/// // Lookup (tries local first, then global)
/// final ref = await registry.lookup('someActor');
/// ref?.send(MyMessage(), null);
/// ```
class LocalRegistry {
  /// Registered actor SendPorts by name.
  final Map<String, SendPort> _actors = {};

  /// Cached IsolateActorRefs.
  final Map<String, IsolateActorRef> _refs = {};

  /// Optional global registry for cross-process lookup.
  final GlobalRegistryClient? _globalRegistry;

  /// Whether to fall back to global registry on local miss.
  final bool fallbackToGlobal;

  /// Creates a LocalRegistry.
  ///
  /// [globalRegistry] - Optional client for cross-process actor lookup.
  /// [fallbackToGlobal] - If true, lookup() checks global registry when
  ///                      actor is not found locally. Default: true.
  LocalRegistry({
    GlobalRegistryClient? globalRegistry,
    this.fallbackToGlobal = true,
  }) : _globalRegistry = globalRegistry;

  /// Registers an actor's SendPort.
  ///
  /// Throws [ArgumentError] if an actor with this name is already registered.
  void register(String name, SendPort port) {
    if (_actors.containsKey(name)) {
      throw ArgumentError('Actor already registered: $name');
    }
    _actors[name] = port;
  }

  /// Unregisters an actor.
  ///
  /// Returns true if the actor was found and removed.
  bool unregister(String name) {
    final removed = _actors.remove(name) != null;
    final ref = _refs.remove(name);
    ref?.close();
    return removed;
  }

  /// Checks if an actor is registered locally.
  bool contains(String name) => _actors.containsKey(name);

  /// Gets all registered actor names.
  Set<String> get names => _actors.keys.toSet();

  /// Looks up an actor by name (local only).
  ///
  /// Returns [IsolateActorRef] if found locally, null otherwise.
  /// Use [lookupGlobal] to check the global registry.
  Future<ActorRef?> lookup(String name) async {
    // Check local registry only
    final port = _actors[name];
    if (port != null) {
      return _refs.putIfAbsent(name, () => IsolateActorRef(name, port));
    }
    return null;
  }

  /// Looks up an actor in the global registry.
  ///
  /// Returns a [LookupResult] with endpoint information.
  /// The caller is responsible for constructing a [RemoteActorRef]
  /// with the appropriate ZmqSender and JsonSerializer.
  Future<LookupResult> lookupGlobal(String name) async {
    if (_globalRegistry == null) {
      return LookupResult.notFound();
    }

    try {
      return await _globalRegistry!.lookupActor(name);
    } catch (e) {
      return LookupResult.notFound();
    }
  }

  /// Synchronous local-only lookup.
  ///
  /// Returns an [IsolateActorRef] if the actor is registered locally,
  /// null otherwise. Does not check global registry.
  IsolateActorRef? lookupLocal(String name) {
    final port = _actors[name];
    if (port == null) return null;
    return _refs.putIfAbsent(name, () => IsolateActorRef(name, port));
  }

  /// Closes all cached refs and clears the registry.
  void close() {
    for (final ref in _refs.values) {
      ref.close();
    }
    _refs.clear();
    _actors.clear();
  }
}

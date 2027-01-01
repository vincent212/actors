/// Isolate-based actors for true parallelism.
///
/// This module provides actors that run in separate Dart isolates,
/// enabling parallel execution for CPU-bound work.
///
/// Key components:
/// - [IsolateActor]: Spawns and manages an actor in a dedicated isolate
/// - [IsolateActorRef]: Reference to an actor in another isolate
/// - [LocalRegistry]: Process-local registry for SendPort exchange
///
/// ## Why Dart Needs LocalRegistry
///
/// Unlike C++/Java/Rust where threads share memory, Dart isolates are
/// completely isolated. To communicate, isolates must exchange SendPorts
/// through a coordinating mechanism - the LocalRegistry.
///
/// ## Lookup Flow
///
/// ```
/// lookup("actorName")
///    |
///    v
/// [Local Registry] -- found? --> IsolateActorRef (SendPort)
///    |
///    | not found, fallbackToGlobal=true
///    v
/// [Global Registry] -- found? --> RemoteActorRef (ZMQ)
/// ```
library isolate;

export 'isolate_actor.dart';
export 'isolate_actor_ref.dart';
export 'isolate_envelope.dart';
export 'local_registry.dart';

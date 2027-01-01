/// M2 Actors - Dart implementation of the multi-language actor framework.
///
/// This library provides actor-based concurrency with cross-language
/// communication via JSON-over-ZMQ.
library m2_actors;

// Core
export 'src/core/actor.dart';
export 'src/core/actor_ref.dart';
export 'src/core/message.dart';
export 'src/core/annotations.dart';

// Local
export 'src/local/manager.dart';
export 'src/local/local_actor_ref.dart';
export 'src/local/envelope.dart';

// Remote
export 'src/remote/json_serializer.dart';
export 'src/remote/message_factory.dart';
export 'src/remote/remote_actor_ref.dart';
export 'src/remote/zmq_sender.dart';
export 'src/remote/zmq_receiver.dart';

// Registry
export 'src/registry/global_registry_client.dart';
export 'src/registry/lookup_result.dart';

// Isolate
export 'src/isolate/isolate_actor.dart';
export 'src/isolate/isolate_actor_ref.dart';
export 'src/isolate/isolate_envelope.dart';
export 'src/isolate/local_registry.dart';

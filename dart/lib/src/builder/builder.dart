import 'package:build/build.dart';
import 'package:source_gen/source_gen.dart';

import 'actor_generator.dart';

/// Builder factory for the actor handler generator.
Builder actorBuilder(BuilderOptions options) =>
    SharedPartBuilder([ActorHandlersGenerator()], 'actor_handlers');

import 'package:meta/meta.dart';

/// Marks a method as a message handler.
///
/// Handler methods must take exactly one parameter that extends [Message].
/// The method name should follow the pattern `onMessageTypeName`.
///
/// Example:
/// ```dart
/// @Handler()
/// void onPingMessage(PingMessage msg) {
///   print('Got ping: ${msg.count}');
/// }
/// ```
@immutable
class Handler {
  const Handler();
}

/// Marks a class as an actor that needs handler code generation.
///
/// Use this annotation on actor classes along with `part` directive
/// to generate the handler dispatch code.
///
/// Example:
/// ```dart
/// part 'my_actor.g.dart';
///
/// @ActorHandlers()
/// class MyActor extends Actor with _$MyActorHandlers {
///   MyActor(String name) : super(name);
///
///   @Handler()
///   void onPingMessage(PingMessage msg) { ... }
/// }
/// ```
@immutable
class ActorHandlers {
  const ActorHandlers();
}

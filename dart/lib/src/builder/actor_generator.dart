import 'package:analyzer/dart/element/element.dart';
import 'package:build/build.dart';
import 'package:source_gen/source_gen.dart';

import '../core/annotations.dart';

/// Generator for actor handler dispatch code.
///
/// Scans classes annotated with [@ActorHandlers] and generates a mixin
/// that overrides the [receive] method to dispatch to handler methods
/// annotated with [@Handler].
class ActorHandlersGenerator extends GeneratorForAnnotation<ActorHandlers> {
  @override
  String generateForAnnotatedElement(
    Element element,
    ConstantReader annotation,
    BuildStep buildStep,
  ) {
    if (element is! ClassElement) {
      throw InvalidGenerationSourceError(
        '@ActorHandlers can only be applied to classes.',
        element: element,
      );
    }

    final classElement = element;
    final className = classElement.name;

    // Find all methods annotated with @Handler
    final handlers = <_HandlerInfo>[];

    for (final method in classElement.methods) {
      final handlerAnnotation = method.metadata.firstWhere(
        (m) => m.element?.enclosingElement?.name == 'Handler',
        orElse: () => throw StateError('No handler annotation'),
      );

      // Check if method has @Handler annotation
      bool hasHandler = false;
      for (final meta in method.metadata) {
        final metaElement = meta.element;
        if (metaElement is ConstructorElement) {
          if (metaElement.enclosingElement.name == 'Handler') {
            hasHandler = true;
            break;
          }
        }
      }

      if (!hasHandler) continue;

      // Validate method signature
      if (method.parameters.length != 1) {
        throw InvalidGenerationSourceError(
          'Handler method must have exactly one parameter.',
          element: method,
        );
      }

      final param = method.parameters.first;
      final paramType = param.type.getDisplayString(withNullability: false);

      handlers.add(_HandlerInfo(
        methodName: method.name,
        messageType: paramType,
      ));
    }

    if (handlers.isEmpty) {
      return '// No handlers found for $className';
    }

    // Generate the mixin
    final buffer = StringBuffer();

    buffer.writeln('mixin _\$${className}Handlers on Actor {');
    buffer.writeln('  @override');
    buffer.writeln('  FutureOr<void> receive(Message msg) {');

    for (final handler in handlers) {
      buffer.writeln('    if (msg is ${handler.messageType}) {');
      buffer.writeln('      ${handler.methodName}(msg);');
      buffer.writeln('      return;');
      buffer.writeln('    }');
    }

    buffer.writeln('  }');
    buffer.writeln('}');

    return buffer.toString();
  }
}

class _HandlerInfo {
  final String methodName;
  final String messageType;

  _HandlerInfo({required this.methodName, required this.messageType});
}

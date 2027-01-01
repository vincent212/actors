/// ConsoleActor - Central monitoring hub for actor introspection
///
/// Matches Python, C++, Java, and Rust ConsoleActor

part 'console_actor.g.dart';

import 'dart:async';
import '../core/actor.dart';
import '../core/annotations.dart';
import '../local/manager.dart';
import 'table.dart';
import 'messages.dart';

/// ConsoleActor - Central monitoring hub
///
/// Provides built-in queries:
/// - "actors"  - List all managed actors
/// - "qlen"    - Show queue lengths (not yet implemented in Dart)
/// - "msg"     - Show message counts (not yet implemented in Dart)
/// - "help"    - Show available commands
@ActorHandlers()
class ConsoleActor extends Actor with _$ConsoleActorHandlers {
  final Manager _managerRef;

  ConsoleActor(String name, this._managerRef) : super(name);

  @Handler()
  void onGet(Get msg) {
    final response = _handleGetSync(msg);
    reply(Page(response));
  }

  @Handler()
  void onCmd(Cmd msg) {
    final cmdBuf = msg.buf.trim();

    if (cmdBuf.isEmpty) {
      reply(CmdR('ERROR: Empty command'));
      return;
    }

    // Parse as Get message
    final getMsg = _parseCommand(cmdBuf);
    final response = _handleGetSync(getMsg);

    reply(CmdR(response));
  }

  String _handleGetSync(Get msg) {
    switch (msg.what) {
      case 'actors':
        return _getActors();
      case 'qlen':
        return _getQueueLengths();
      case 'msg':
        return _getMessageCounts();
      case 'help':
        return _getHelp();
      default:
        return 'ERROR: Unknown query \'${msg.what}\'\nTry \'help\' for available commands';
    }
  }

  String _getActors() {
    final table = Table('Actors', ['Name', 'Type']);

    // Get all actors from manager
    // Note: Manager would need to expose actor registry for this to work
    // This is a placeholder
    table.addRow();
    table.setValue(name);
    table.setValue('ConsoleActor');

    return table.toJson();
  }

  String _getQueueLengths() {
    final table = Table('Queue Lengths', ['Actor', 'Queue Size']);
    // Placeholder - Dart actors don't expose queue length yet
    return table.toJson();
  }

  String _getMessageCounts() {
    final table = Table('Message Counts', ['Actor', 'Pending Messages']);
    // Placeholder - Dart actors don't track message counts yet
    return table.toJson();
  }

  String _getHelp() {
    return '''Dart Actor Framework Console
==============================

Built-in Commands:
  actors      - List all managed actors
  qlen        - Show queue lengths for actors
  msg         - Show message counts by actor
  help        - Show this help message

Custom Queries (via Get message):
  Send Get(what, kv) to query specific actors.
  Actors respond with Page(table.toJson())

Example MQ0 Commands:
  get actors
  get qlen
  get msg
  get status         (forwarded to actor if implemented)
  get positions      (forwarded to actor if implemented)
''';
  }

  Get _parseCommand(String cmdBuf) {
    final parts = cmdBuf.split(RegExp(r'\s+'));
    if (parts.isEmpty) {
      return Get('help');
    }

    final cmd = parts[0].toLowerCase();

    // Direct commands
    if (cmd == 'actors' || cmd == 'qlen' || cmd == 'msg' || cmd == 'help') {
      return Get(cmd);
    }

    // "get <what> [key=value ...]" format
    if (cmd == 'get') {
      if (parts.length < 2) {
        return Get('help');
      }

      final what = parts[1];

      // Parse key=value pairs
      final kv = <String, String>{};
      for (var i = 2; i < parts.length; i++) {
        final param = parts[i];
        final eqPos = param.indexOf('=');
        if (eqPos != -1) {
          final key = param.substring(0, eqPos);
          final val = param.substring(eqPos + 1);
          kv[key] = val;
        }
      }

      return Get(what, kv);
    }

    // Unknown command
    return Get('help');
  }
}

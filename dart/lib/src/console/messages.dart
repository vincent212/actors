/// Console messages for monitoring infrastructure
///
/// Matches Python, C++, Java, and Rust console message APIs

import '../core/message.dart';

/// Get - Query message requesting information from an actor
class Get extends Message {
  final String what;
  final Map<String, String> kv;

  Get(this.what, [Map<String, String>? params]) : kv = params ?? {};

  @override
  int get messageId => 200; // Matches C++ ID
}

/// Page - Response message containing query results
class Page extends Message {
  final String val;

  Page(this.val);

  @override
  int get messageId => 201; // Matches C++ ID
}

/// Cmd - Command message for console operations
class Cmd extends Message {
  final String buf;

  Cmd(this.buf);

  @override
  int get messageId => 202; // Matches C++ ID
}

/// CmdR - Command response message
class CmdR extends Message {
  final String res;

  CmdR(this.res);

  @override
  int get messageId => 203; // Matches C++ ID
}

/// PollTimeout - Internal message for MQ0Server polling cycle
class PollTimeout extends Message {
  @override
  int get messageId => 204; // Matches C++ ID
}

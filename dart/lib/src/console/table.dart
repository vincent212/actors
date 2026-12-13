/// Table - JSON and tab-delimited table formatting for monitoring
///
/// Matches Python Table, C++ Table, Java Table, and Rust Table

import 'dart:convert';

/// Table for formatting query results
///
/// Supports both JSON (modern) and tab-delimited (legacy) output formats.
class Table {
  final String title;
  final List<String> columns;
  final List<List<dynamic>> rows = [];
  List<dynamic> _currentRow = [];

  Table(this.title, this.columns);

  /// Add a new row (finalizes current row if any)
  void addRow() {
    if (_currentRow.isNotEmpty) {
      rows.add(List.from(_currentRow));
      _currentRow.clear();
    }
  }

  /// Set a value in the current row
  ///
  /// Call addRow() first, then setValue() for each column.
  void setValue(dynamic value) {
    _currentRow.add(value);
  }

  /// Convert to JSON string
  ///
  /// If [pretty] is true, pretty-print with indentation
  String toJson({bool pretty = true}) {
    // Finalize current row
    if (_currentRow.isNotEmpty) {
      rows.add(List.from(_currentRow));
      _currentRow.clear();
    }

    final data = {
      'title': title,
      'columns': columns,
      'rows': rows,
    };

    if (pretty) {
      const encoder = JsonEncoder.withIndent('  ');
      return encoder.convert(data);
    } else {
      return jsonEncode(data);
    }
  }

  /// Convert to tab-delimited string (legacy format)
  @override
  String toString() {
    // Finalize current row
    if (_currentRow.isNotEmpty) {
      rows.add(List.from(_currentRow));
      _currentRow.clear();
    }

    final buffer = StringBuffer();

    // Header: title\tcol1\tcol2\t...
    buffer.write(title);
    for (final col in columns) {
      buffer.write('\t');
      buffer.write(col);
    }
    buffer.writeln();

    // Rows
    for (final row in rows) {
      for (var i = 0; i < row.length; i++) {
        if (i > 0) buffer.write('\t');
        buffer.write(row[i]);
      }
      buffer.writeln();
    }

    return buffer.toString();
  }

  /// Get number of rows
  int get rowCount => rows.length;
}

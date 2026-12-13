/// Result of looking up an actor in the GlobalRegistry.
class LookupResult {
  /// Whether the actor was found.
  final bool found;

  /// Whether multiple actors with the same name were found.
  final bool ambiguous;

  /// The endpoint of the found actor (if unambiguous).
  final String? endpoint;

  /// The manager ID of the found actor (if unambiguous).
  final String? managerId;

  /// Error message if lookup failed.
  final String? error;

  LookupResult._({
    required this.found,
    this.ambiguous = false,
    this.endpoint,
    this.managerId,
    this.error,
  });

  /// Creates a successful lookup result.
  factory LookupResult.success({
    required String endpoint,
    required String managerId,
  }) {
    return LookupResult._(
      found: true,
      endpoint: endpoint,
      managerId: managerId,
    );
  }

  /// Creates a not-found result.
  factory LookupResult.notFound() {
    return LookupResult._(found: false);
  }

  /// Creates an ambiguous result (multiple actors with same name).
  factory LookupResult.ambiguousResult() {
    return LookupResult._(
      found: true,
      ambiguous: true,
    );
  }

  /// Creates an error result.
  factory LookupResult.withError(String error) {
    return LookupResult._(
      found: false,
      error: error,
    );
  }

  /// Whether the lookup succeeded (found and not ambiguous).
  bool get isSuccess => found && !ambiguous;
}

import 'dart:isolate';

/// Message types for communication between worker isolates and UnifiedRegistry.
///
/// These use List<dynamic> serialization because SendPort can only transfer
/// primitive types, Lists, Maps, SendPorts, and a few other types.

// ─────────────────────────────────────────────────────────────
// REQUEST TYPES (Worker → Registry)
// ─────────────────────────────────────────────────────────────

/// Base class for registry requests from worker isolates.
abstract class RegistryRequest {
  /// Convert to a form that can be sent via SendPort.
  List<dynamic> toSendable();

  /// Parse a request from SendPort data.
  static RegistryRequest fromSendable(List<dynamic> data) {
    final type = data[0] as String;
    switch (type) {
      case 'lookup':
        return RegistryLookupRequest.fromSendable(data);
      case 'forward':
        return RegistryForwardRequest.fromSendable(data);
      case 'register':
        return RegistryRegisterRequest.fromSendable(data);
      default:
        throw ArgumentError('Unknown registry request type: $type');
    }
  }
}

/// Request to look up an actor by name.
class RegistryLookupRequest extends RegistryRequest {
  /// Name of the actor to find.
  final String actorName;

  /// Port to send the response to.
  final SendPort replyPort;

  RegistryLookupRequest(this.actorName, this.replyPort);

  @override
  List<dynamic> toSendable() => ['lookup', actorName, replyPort];

  static RegistryLookupRequest fromSendable(List<dynamic> data) {
    return RegistryLookupRequest(
      data[1] as String,
      data[2] as SendPort,
    );
  }
}

/// Request to forward a message to an actor.
///
/// Used when the worker isolate can't reach the target directly
/// (e.g., target is a Manager actor or Swift actor).
class RegistryForwardRequest extends RegistryRequest {
  /// Target actor name.
  final String targetActor;

  /// Sender actor name (for reply routing).
  final String senderActor;

  /// Sender's SendPort (for replies back to worker).
  final SendPort? senderPort;

  /// Message type name.
  final String messageType;

  /// Serialized message data.
  final Map<String, dynamic> messageData;

  RegistryForwardRequest({
    required this.targetActor,
    required this.senderActor,
    this.senderPort,
    required this.messageType,
    required this.messageData,
  });

  @override
  List<dynamic> toSendable() => [
        'forward',
        targetActor,
        senderActor,
        senderPort,
        messageType,
        messageData,
      ];

  static RegistryForwardRequest fromSendable(List<dynamic> data) {
    return RegistryForwardRequest(
      targetActor: data[1] as String,
      senderActor: data[2] as String,
      senderPort: data[3] as SendPort?,
      messageType: data[4] as String,
      messageData: Map<String, dynamic>.from(data[5] as Map),
    );
  }
}

/// Request from worker isolate to register itself.
///
/// Sent when isolate actor starts up and has its SendPort ready.
class RegistryRegisterRequest extends RegistryRequest {
  /// Actor name to register.
  final String actorName;

  /// Actor's SendPort for receiving messages.
  final SendPort actorPort;

  RegistryRegisterRequest(this.actorName, this.actorPort);

  @override
  List<dynamic> toSendable() => ['register', actorName, actorPort];

  static RegistryRegisterRequest fromSendable(List<dynamic> data) {
    return RegistryRegisterRequest(
      data[1] as String,
      data[2] as SendPort,
    );
  }
}

// ─────────────────────────────────────────────────────────────
// RESPONSE TYPES (Registry → Worker)
// ─────────────────────────────────────────────────────────────

/// Response to a lookup request.
class RegistryLookupResponse {
  /// Name of the actor that was looked up.
  final String actorName;

  /// Whether the actor was found.
  final bool found;

  /// Type of actor: 'manager', 'isolate', 'swift', or null if not found.
  final String? actorType;

  /// SendPort for isolate actors (null for manager/swift).
  final SendPort? sendPort;

  RegistryLookupResponse({
    required this.actorName,
    required this.found,
    this.actorType,
    this.sendPort,
  });

  /// Create a "not found" response.
  factory RegistryLookupResponse.notFound(String actorName) {
    return RegistryLookupResponse(
      actorName: actorName,
      found: false,
    );
  }

  /// Create a response for a manager actor.
  factory RegistryLookupResponse.manager(String actorName) {
    return RegistryLookupResponse(
      actorName: actorName,
      found: true,
      actorType: 'manager',
    );
  }

  /// Create a response for an isolate actor.
  factory RegistryLookupResponse.isolate(String actorName, SendPort port) {
    return RegistryLookupResponse(
      actorName: actorName,
      found: true,
      actorType: 'isolate',
      sendPort: port,
    );
  }

  /// Create a response for a Swift actor.
  factory RegistryLookupResponse.swift(String actorName) {
    return RegistryLookupResponse(
      actorName: actorName,
      found: true,
      actorType: 'swift',
    );
  }

  List<dynamic> toSendable() => [actorName, found, actorType, sendPort];

  static RegistryLookupResponse fromSendable(List<dynamic> data) {
    return RegistryLookupResponse(
      actorName: data[0] as String,
      found: data[1] as bool,
      actorType: data[2] as String?,
      sendPort: data[3] as SendPort?,
    );
  }
}

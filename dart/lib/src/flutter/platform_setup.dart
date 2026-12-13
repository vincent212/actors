import 'package:flutter/foundation.dart';
import '../core/message.dart';
import '../generated/messages.dart';

/// Platform-specific setup utilities for M2 Actors.
///
/// This file provides helper functions for setting up the actor system
/// on different platforms.

/// Create a message factory that includes all generated message types.
///
/// This function returns a factory that can deserialize all messages
/// defined in the schema.
///
/// ## Usage
///
/// ```dart
/// final plugin = await M2ActorsPlugin.initialize(
///   factory: createMessageFactory(),
/// );
/// ```
Message? Function(String type, Map<String, dynamic> data) createMessageFactory({
  List<Message? Function(String type, Map<String, dynamic> data)>? customFactories,
}) {
  return (String type, Map<String, dynamic> data) {
    // Try generated factory first
    final generated = GeneratedMessageFactory.create(type, data);
    if (generated != null) {
      return generated;
    }

    // Try custom factories
    if (customFactories != null) {
      for (final factory in customFactories) {
        final message = factory(type, data);
        if (message != null) {
          return message;
        }
      }
    }

    // Built-in framework messages
    switch (type) {
      case 'StartMessage':
        return StartMessage.fromMap(data);
      case 'ShutdownMessage':
        return ShutdownMessage.fromMap(data);
      case 'PingMessage':
        return PingMessage.fromMap(data);
      case 'PongMessage':
        return PongMessage.fromMap(data);
      default:
        return null;
    }
  };
}

/// Check if the current platform supports Platform Channels to Swift.
bool get isSwiftPlatformAvailable {
  return defaultTargetPlatform == TargetPlatform.iOS ||
         defaultTargetPlatform == TargetPlatform.macOS;
}

/// Check if running on iOS.
bool get isIOS => defaultTargetPlatform == TargetPlatform.iOS;

/// Check if running on Android.
bool get isAndroid => defaultTargetPlatform == TargetPlatform.android;

/// Check if running on macOS.
bool get isMacOS => defaultTargetPlatform == TargetPlatform.macOS;

/// Platform configuration for M2 Actors.
class PlatformConfig {
  /// Whether to enable Platform Channel transport.
  final bool enablePlatformChannel;

  /// Whether to enable ZMQ transport (for non-Swift communication).
  final bool enableZmq;

  /// Custom message factories.
  final List<Message? Function(String type, Map<String, dynamic> data)>? customFactories;

  /// Creates a platform configuration.
  const PlatformConfig({
    this.enablePlatformChannel = true,
    this.enableZmq = false,
    this.customFactories,
  });

  /// Default configuration for iOS.
  ///
  /// Enables Platform Channel for Swift communication.
  static const PlatformConfig ios = PlatformConfig(
    enablePlatformChannel: true,
    enableZmq: false,
  );

  /// Default configuration for Android.
  ///
  /// Platform Channel is available but typically used for different purposes.
  static const PlatformConfig android = PlatformConfig(
    enablePlatformChannel: true,
    enableZmq: false,
  );

  /// Default configuration for desktop/server.
  ///
  /// Uses ZMQ for remote communication.
  static const PlatformConfig desktop = PlatformConfig(
    enablePlatformChannel: false,
    enableZmq: true,
  );

  /// Get the recommended configuration for the current platform.
  static PlatformConfig get current {
    if (isIOS || isMacOS) {
      return ios;
    } else if (isAndroid) {
      return android;
    } else {
      return desktop;
    }
  }
}

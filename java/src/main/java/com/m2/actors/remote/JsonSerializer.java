package com.m2.actors.remote;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.m2.actors.core.Message;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON serializer for actor messages.
 * Wire format matches C++ Serialization.hpp for cross-language compatibility.
 *
 * <pre>
 * {
 *   "sender_actor": "ActorName",
 *   "sender_endpoint": "tcp://localhost:5555",
 *   "receiver": "TargetActor",
 *   "message_type": "PingMessage",
 *   "message": { ... message fields ... }
 * }
 * </pre>
 */
public class JsonSerializer {

    private final ObjectMapper mapper = new ObjectMapper();
    private final MessageFactory factory;

    /**
     * Creates a serializer with the given message factory.
     *
     * @param factory Factory for creating message instances
     */
    public JsonSerializer(MessageFactory factory) {
        this.factory = factory;
    }

    /**
     * Serializes a message to JSON bytes.
     *
     * @param senderActor    Name of the sending actor
     * @param senderEndpoint ZMQ endpoint of the sender's manager
     * @param receiver       Name of the receiving actor
     * @param msg            The message to serialize
     * @return JSON bytes
     */
    public byte[] serialize(String senderActor, String senderEndpoint,
                           String receiver, Message msg) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("sender_actor", senderActor);
            envelope.put("sender_endpoint", senderEndpoint);
            envelope.put("receiver", receiver);
            envelope.put("message_type", msg.getMessageType());
            envelope.put("message", msg.toMap());
            return mapper.writeValueAsBytes(envelope);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize message", e);
        }
    }

    /**
     * Deserializes JSON bytes to a message.
     *
     * @param data JSON bytes
     * @return Deserialized message with routing information
     */
    public DeserializedMessage deserialize(byte[] data) {
        try {
            Map<String, Object> envelope = mapper.readValue(data,
                new TypeReference<Map<String, Object>>() {});

            String senderActor = (String) envelope.get("sender_actor");
            String senderEndpoint = (String) envelope.get("sender_endpoint");
            String receiver = (String) envelope.get("receiver");
            String messageType = (String) envelope.get("message_type");

            @SuppressWarnings("unchecked")
            Map<String, Object> msgData = (Map<String, Object>) envelope.get("message");

            Message msg = factory.create(messageType, msgData);

            return new DeserializedMessage(
                senderActor, senderEndpoint, receiver, messageType, msg);
        } catch (Exception e) {
            throw new RuntimeException("Failed to deserialize message", e);
        }
    }
}

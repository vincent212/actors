package com.m2.actors.remote;

import com.m2.actors.core.Message;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Factory for creating Message instances from deserialized data.
 * Uses reflection to find static fromMap methods on message classes.
 */
public class MessageFactory {

    private final Map<String, Class<? extends Message>> registry = new ConcurrentHashMap<>();

    /**
     * Registers a message type for deserialization.
     *
     * @param typeName     The message type name (from getMessageType())
     * @param messageClass The message class
     */
    public void register(String typeName, Class<? extends Message> messageClass) {
        registry.put(typeName, messageClass);
    }

    /**
     * Creates a message from a type name and data map.
     *
     * @param typeName The message type name
     * @param data     The message data
     * @return The created message
     * @throws RuntimeException if the type is unknown or creation fails
     */
    public Message create(String typeName, Map<String, Object> data) {
        Class<? extends Message> clazz = registry.get(typeName);
        if (clazz == null) {
            throw new RuntimeException("Unknown message type: " + typeName);
        }

        try {
            // Try static fromMap method first
            Method fromMap = clazz.getMethod("fromMap", Map.class);
            return (Message) fromMap.invoke(null, data);
        } catch (NoSuchMethodException e) {
            // Fall back to reflection-based construction
            return Message.fromReflection(clazz, data);
        } catch (Exception e) {
            throw new RuntimeException("Failed to create message of type " + typeName, e);
        }
    }

    /**
     * Returns true if the given type is registered.
     */
    public boolean isRegistered(String typeName) {
        return registry.containsKey(typeName);
    }
}

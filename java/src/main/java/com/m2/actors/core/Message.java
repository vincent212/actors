package com.m2.actors.core;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base type for all actor messages.
 * Messages are immutable data containers that actors send to each other.
 *
 * All serialization methods have reflection-based defaults:
 * - getMessageType() -> class simple name
 * - toMap() -> all declared fields by name
 * - fromReflection() -> match fields to longest constructor
 *
 * For local (in-process) messaging, just implement this interface
 * with a Java record — no overrides needed.
 */
public interface Message {

    /**
     * Returns the message type name used for serialization.
     * Defaults to the simple class name via reflection.
     * Override only if the wire name must differ (e.g., to match C++ naming).
     */
    default String getMessageType() {
        return getClass().getSimpleName();
    }

    /**
     * Converts this message to a map for JSON serialization.
     * Default uses reflection over declared fields.
     * Override for custom serialization or field naming.
     */
    default Map<String, Object> toMap() {
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Field f : getClass().getDeclaredFields()) {
                f.setAccessible(true);
                map.put(f.getName(), f.get(this));
            }
            return map;
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to serialize " + getClass().getSimpleName(), e);
        }
    }

    /**
     * Creates a message from a deserialized map using reflection.
     * Finds the constructor with the most parameters and matches fields by type.
     */
    static <T extends Message> T fromReflection(Class<T> clazz, Map<String, Object> data) {
        try {
            Field[] fields = clazz.getDeclaredFields();
            var constructors = clazz.getDeclaredConstructors();

            // Find constructor with most params (the "all-args" constructor)
            var ctor = java.util.Arrays.stream(constructors)
                .max(java.util.Comparator.comparingInt(c -> c.getParameterCount()))
                .orElseThrow(() -> new RuntimeException("No constructor found for " + clazz.getSimpleName()));

            ctor.setAccessible(true);
            var paramTypes = ctor.getParameterTypes();
            Object[] args = new Object[paramTypes.length];

            // Match constructor params to fields by position
            for (int i = 0; i < paramTypes.length && i < fields.length; i++) {
                fields[i].setAccessible(true);
                String fieldName = fields[i].getName();
                Object value = data.get(fieldName);
                args[i] = coerce(value, paramTypes[i]);
            }

            @SuppressWarnings("unchecked")
            T result = (T) ctor.newInstance(args);
            return result;
        } catch (Exception e) {
            throw new RuntimeException("Failed to deserialize " + clazz.getSimpleName(), e);
        }
    }

    /**
     * Coerce a deserialized value (from JSON) to the expected Java type.
     * Handles Number -> int/long/double/float conversions.
     */
    private static Object coerce(Object value, Class<?> target) {
        if (value == null) {
            // Return primitive defaults for null values
            if (target == int.class) return 0;
            if (target == long.class) return 0L;
            if (target == double.class) return 0.0;
            if (target == float.class) return 0.0f;
            if (target == boolean.class) return false;
            return null;
        }
        if (target.isAssignableFrom(value.getClass())) return value;

        if (value instanceof Number num) {
            if (target == int.class || target == Integer.class) return num.intValue();
            if (target == long.class || target == Long.class) return num.longValue();
            if (target == double.class || target == Double.class) return num.doubleValue();
            if (target == float.class || target == Float.class) return num.floatValue();
        }
        return value;
    }
}

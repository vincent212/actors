package com.m2.actors.remote;

import com.m2.actors.core.Message;
import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for MessageFactory.
 */
class MessageFactoryTest {

    private MessageFactory factory;

    @BeforeEach
    void setUp() {
        factory = new MessageFactory();
    }

    @Test
    void testRegister() {
        assertFalse(factory.isRegistered("PingMessage"));

        factory.register("PingMessage", PingMessage.class);

        assertTrue(factory.isRegistered("PingMessage"));
    }

    @Test
    void testRegisterMultiple() {
        factory.register("PingMessage", PingMessage.class);
        factory.register("PongMessage", PongMessage.class);
        factory.register("DataMessage", DataMessage.class);

        assertTrue(factory.isRegistered("PingMessage"));
        assertTrue(factory.isRegistered("PongMessage"));
        assertTrue(factory.isRegistered("DataMessage"));
        assertFalse(factory.isRegistered("UnknownMessage"));
    }

    @Test
    void testCreatePingMessage() {
        factory.register("PingMessage", PingMessage.class);

        Map<String, Object> data = Map.of("count", 42);
        Message msg = factory.create("PingMessage", data);

        assertTrue(msg instanceof PingMessage);
        assertEquals(42, ((PingMessage) msg).getCount());
    }

    @Test
    void testCreatePongMessage() {
        factory.register("PongMessage", PongMessage.class);

        Map<String, Object> data = Map.of("count", 99);
        Message msg = factory.create("PongMessage", data);

        assertTrue(msg instanceof PongMessage);
        assertEquals(99, ((PongMessage) msg).getCount());
    }

    @Test
    void testCreateDataMessage() {
        factory.register("DataMessage", DataMessage.class);

        Map<String, Object> data = Map.of("value", "hello", "number", 123);
        Message msg = factory.create("DataMessage", data);

        assertTrue(msg instanceof DataMessage);
        DataMessage dm = (DataMessage) msg;
        assertEquals("hello", dm.getValue());
        assertEquals(123, dm.getNumber());
    }

    @Test
    void testCreateUnknownTypeThrows() {
        factory.register("PingMessage", PingMessage.class);

        Map<String, Object> data = Map.of("count", 1);

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
            factory.create("UnknownMessage", data));

        assertTrue(ex.getMessage().contains("Unknown message type"));
    }

    @Test
    void testReregisterOverwrites() {
        factory.register("TestMsg", PingMessage.class);
        assertTrue(factory.isRegistered("TestMsg"));

        // Re-register with different class (unusual but should work)
        factory.register("TestMsg", PongMessage.class);

        // Should use the new registration
        Map<String, Object> data = Map.of("count", 5);
        Message msg = factory.create("TestMsg", data);

        // The new registration is PongMessage
        assertTrue(msg instanceof PongMessage);
    }

    @Test
    void testHandlesIntegerAndLong() {
        factory.register("PingMessage", PingMessage.class);

        // JSON parsers may return Integer or Long for numbers
        Map<String, Object> intData = Map.of("count", 42);
        Map<String, Object> longData = Map.of("count", 42L);

        PingMessage fromInt = (PingMessage) factory.create("PingMessage", intData);
        PingMessage fromLong = (PingMessage) factory.create("PingMessage", longData);

        assertEquals(42, fromInt.getCount());
        assertEquals(42, fromLong.getCount());
    }

    @Test
    void testEmptyData() {
        factory.register("PingMessage", PingMessage.class);

        // Empty map should work if message handles missing fields
        Map<String, Object> emptyData = Map.of();

        PingMessage msg = (PingMessage) factory.create("PingMessage", emptyData);
        // PingMessage.fromMap handles missing count by defaulting to 0
        assertEquals(0, msg.getCount());
    }
}

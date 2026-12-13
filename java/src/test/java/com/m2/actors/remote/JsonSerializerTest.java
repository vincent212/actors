package com.m2.actors.remote;

import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for JsonSerializer.
 */
class JsonSerializerTest {

    private MessageFactory factory;
    private JsonSerializer serializer;

    @BeforeEach
    void setUp() {
        factory = new MessageFactory();
        factory.register("PingMessage", PingMessage.class);
        factory.register("PongMessage", PongMessage.class);
        factory.register("DataMessage", DataMessage.class);
        serializer = new JsonSerializer(factory);
    }

    @Test
    void testSerializePingMessage() {
        PingMessage msg = new PingMessage(42);

        byte[] data = serializer.serialize(
            "sender", "tcp://localhost:5555", "receiver", msg);

        assertNotNull(data);
        assertTrue(data.length > 0);

        String json = new String(data);
        assertTrue(json.contains("\"sender_actor\":\"sender\""));
        assertTrue(json.contains("\"receiver\":\"receiver\""));
        assertTrue(json.contains("\"message_type\":\"PingMessage\""));
        assertTrue(json.contains("\"count\":42"));
    }

    @Test
    void testRoundTrip() {
        PingMessage original = new PingMessage(99);

        byte[] data = serializer.serialize(
            "sender_actor", "tcp://localhost:5555", "target_actor", original);

        DeserializedMessage dm = serializer.deserialize(data);

        assertEquals("sender_actor", dm.senderActor());
        assertEquals("tcp://localhost:5555", dm.senderEndpoint());
        assertEquals("target_actor", dm.receiver());
        assertEquals("PingMessage", dm.messageType());

        assertTrue(dm.message() instanceof PingMessage);
        assertEquals(99, ((PingMessage) dm.message()).getCount());
    }

    @Test
    void testDataMessageRoundTrip() {
        DataMessage original = new DataMessage("hello", 123);

        byte[] data = serializer.serialize(
            "src", "tcp://host:1234", "dst", original);

        DeserializedMessage dm = serializer.deserialize(data);

        assertTrue(dm.message() instanceof DataMessage);
        DataMessage result = (DataMessage) dm.message();
        assertEquals("hello", result.getValue());
        assertEquals(123, result.getNumber());
    }

    @Test
    void testUnknownMessageType() {
        // Create JSON manually with unknown type
        String json = "{" +
            "\"sender_actor\": \"a\"," +
            "\"sender_endpoint\": \"tcp://x:1\"," +
            "\"receiver\": \"b\"," +
            "\"message_type\": \"UnknownMessage\"," +
            "\"message\": {}" +
            "}";

        assertThrows(RuntimeException.class, () ->
            serializer.deserialize(json.getBytes()));
    }
}

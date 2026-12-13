package com.m2.actors.local;

import com.m2.actors.core.Message;
import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Envelope message container.
 */
class EnvelopeTest {

    @Test
    void testConstruction() {
        PingMessage msg = new PingMessage(42);
        Envelope env = new Envelope("sender", "receiver", msg);

        assertEquals("sender", env.sender());
        assertEquals("receiver", env.receiver());
        assertSame(msg, env.message());
    }

    @Test
    void testNullSender() {
        PingMessage msg = new PingMessage(1);
        Envelope env = new Envelope(null, "receiver", msg);

        assertNull(env.sender());
        assertEquals("receiver", env.receiver());
        assertSame(msg, env.message());
    }

    @Test
    void testNullMessage() {
        // Envelope should allow null message (though this is unusual)
        Envelope env = new Envelope("sender", "receiver", null);

        assertEquals("sender", env.sender());
        assertEquals("receiver", env.receiver());
        assertNull(env.message());
    }

    @Test
    void testDifferentMessageTypes() {
        // Test with different message types
        PingMessage ping = new PingMessage(10);
        PongMessage pong = new PongMessage(20);
        DataMessage data = new DataMessage("test", 100);

        Envelope pingEnv = new Envelope("a", "b", ping);
        Envelope pongEnv = new Envelope("b", "a", pong);
        Envelope dataEnv = new Envelope("c", "d", data);

        assertTrue(pingEnv.message() instanceof PingMessage);
        assertTrue(pongEnv.message() instanceof PongMessage);
        assertTrue(dataEnv.message() instanceof DataMessage);

        assertEquals(10, ((PingMessage) pingEnv.message()).getCount());
        assertEquals(20, ((PongMessage) pongEnv.message()).getCount());
        assertEquals("test", ((DataMessage) dataEnv.message()).getValue());
    }

    @Test
    void testReceiverIsRequired() {
        // Even though null is technically allowed, receiver should typically be set
        PingMessage msg = new PingMessage();
        Envelope env = new Envelope("sender", "target_actor", msg);

        assertNotNull(env.receiver());
        assertEquals("target_actor", env.receiver());
    }
}

package com.m2.actors.core;

import com.m2.actors.core.TestMessages.*;
import com.m2.actors.local.Manager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Actor class and reflection-based message handlers.
 */
class ActorTest {

    /**
     * Test actor that counts ping messages.
     */
    static class CountingActor extends Actor {
        int pingCount = 0;
        int pongCount = 0;

        public CountingActor(String name) {
            super(name);
        }

        void on(PingMessage msg) {
            pingCount++;
        }

        void on(PongMessage msg) {
            pongCount++;
        }
    }

    @Test
    void testHandlerDiscovery() {
        CountingActor actor = new CountingActor("test");

        // Verify handlers were discovered
        var handledTypes = actor.getHandledMessageTypes();
        assertTrue(containsClass(handledTypes, PingMessage.class));
        assertTrue(containsClass(handledTypes, PongMessage.class));
    }

    @Test
    void testMessageHandling() {
        CountingActor actor = new CountingActor("test");

        actor.receive(new PingMessage());
        assertEquals(1, actor.pingCount);
        assertEquals(0, actor.pongCount);

        actor.receive(new PongMessage());
        assertEquals(1, actor.pingCount);
        assertEquals(1, actor.pongCount);

        actor.receive(new PingMessage());
        actor.receive(new PingMessage());
        assertEquals(3, actor.pingCount);
    }

    @Test
    void testUnhandledMessage() {
        CountingActor actor = new CountingActor("test");

        // DataMessage has no handler - should not throw
        actor.receive(new DataMessage("test", 42));

        assertEquals(0, actor.pingCount);
        assertEquals(0, actor.pongCount);
    }

    @Test
    void testActorName() {
        Actor actor = new CountingActor("my-actor");
        assertEquals("my-actor", actor.getName());
    }

    @Test
    void testFullId() {
        Manager manager = new Manager("tcp://localhost:5555", "test_group");
        CountingActor actor = new CountingActor("test");
        manager.spawn(actor);

        assertEquals("test_group.test", actor.getFullId());
    }

    @Test
    void testStopGracefulShutdown() throws InterruptedException {
        CountingActor actor = new CountingActor("stop-test");
        Manager manager = new Manager("tcp://localhost:5556");
        manager.spawn(actor);

        // Give actor time to start its runLoop
        Thread.sleep(50);

        // Send a message to verify actor is running
        actor.receive(new PingMessage());
        assertEquals(1, actor.pingCount);

        // Stop should not throw NPE (fixed bug: null envelope handling)
        actor.stop();

        // Give time for stop to process
        Thread.sleep(50);

        // Actor thread should have exited
        Thread actorThread = actor.getActorThread();
        assertNotNull(actorThread);
        assertFalse(actorThread.isAlive(), "Actor thread should have stopped");
    }

    @Test
    void testStopWhileBlocked() throws InterruptedException {
        CountingActor actor = new CountingActor("blocked-stop-test");
        Manager manager = new Manager("tcp://localhost:5557");
        manager.spawn(actor);

        // Give actor time to start and block on empty mailbox
        Thread.sleep(50);

        // Stop actor while it's blocked waiting for messages
        // This tests the null envelope wake-up mechanism
        actor.stop();

        // Give time for stop to process
        Thread.sleep(100);

        // Actor thread should have exited cleanly (no NPE)
        Thread actorThread = actor.getActorThread();
        assertNotNull(actorThread);
        assertFalse(actorThread.isAlive(), "Actor thread should have stopped after wake-up");
    }

    private boolean containsClass(Iterable<Class<?>> classes, Class<?> target) {
        for (Class<?> c : classes) {
            if (c.equals(target)) {
                return true;
            }
        }
        return false;
    }
}

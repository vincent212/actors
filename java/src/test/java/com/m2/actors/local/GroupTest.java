package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the Group class.
 *
 * These tests verify:
 * 1. Basic Group functionality (add, start, end)
 * 2. Same-thread detection (no race conditions)
 * 3. Deterministic message ordering
 */
public class GroupTest {

    /**
     * Simple test message with a value.
     */
    public static class TestMessage implements Message {
        private final int value;

        public TestMessage(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    /**
     * Actor that counts messages received.
     */
    public static class CountingActor extends Actor {
        private final AtomicInteger count;

        public CountingActor(String name, AtomicInteger count) {
            super(name);
            this.count = count;
        }

        public void on(TestMessage msg) {
            count.addAndGet(msg.getValue());
        }

        public void on(Group.StartMessage msg) {
            // Handle start
        }

        public void on(Group.ShutdownMessage msg) {
            // Handle shutdown
        }
    }

    /**
     * Actor that tracks message order.
     */
    public static class OrderTrackingActor extends Actor {
        private final List<Integer> order;

        public OrderTrackingActor(String name, List<Integer> order) {
            super(name);
            this.order = order;
        }

        public void on(TestMessage msg) {
            order.add(msg.getValue());
        }

        public void on(Group.StartMessage msg) {
            // Handle start
        }

        public void on(Group.ShutdownMessage msg) {
            // Handle shutdown
        }
    }

    @Test
    public void testGroupCreation() {
        Group group = new Group("test_group");
        assertEquals("test_group", group.getName());
        assertFalse(group.isRunning());
    }

    @Test
    public void testGroupAddActors() {
        Group group = new Group("test_group");
        AtomicInteger count = new AtomicInteger(0);

        ActorRef ref1 = group.add("actor1", new CountingActor("actor1", count));
        ActorRef ref2 = group.add("actor2", new CountingActor("actor2", count));

        assertNotNull(group.getRef("actor1"));
        assertNotNull(group.getRef("actor2"));
        assertNull(group.getRef("actor3"));

        assertEquals("actor1", ref1.getName());
        assertEquals("actor2", ref2.getName());
    }

    @Test
    public void testGroupGetNames() {
        Group group = new Group("test_group");
        AtomicInteger count = new AtomicInteger(0);

        group.add("actor1", new CountingActor("actor1", count));
        group.add("actor2", new CountingActor("actor2", count));

        var names = group.getNames();
        assertEquals(2, names.size());
        assertTrue(names.contains("actor1"));
        assertTrue(names.contains("actor2"));
    }

    @Test
    public void testGroupStartAndRunning() {
        Group group = new Group("test_group");
        AtomicInteger count = new AtomicInteger(0);

        group.add("actor", new CountingActor("actor", count));

        assertFalse(group.isRunning());
        group.start();
        assertTrue(group.isRunning());
        group.shutdown();
        assertFalse(group.isRunning());
    }

    @Test
    public void testGroupSingleThreadSequential() {
        // This test verifies that Group processes messages in order
        // (single-threaded guarantee)
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        Group group = new Group("test_group");

        ActorRef actorRef = group.add("tracker", new OrderTrackingActor("tracker", order));
        group.start();

        // Process Start messages first
        group.runUntilEmpty();

        // Send 10 messages - with same-thread detection, they go directly to pending
        for (int i = 0; i < 10; i++) {
            actorRef.send(new TestMessage(i), null);
        }

        // Process all messages - no sleep needed with same-thread detection
        group.runUntilEmpty();

        group.end();

        // Messages should be processed IN ORDER (single thread guarantee)
        List<Integer> expected = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertEquals(expected, order);
    }

    @Test
    public void testGroupRunOnce() {
        AtomicInteger count = new AtomicInteger(0);
        Group group = new Group("test_group");

        ActorRef actorRef = group.add("counter", new CountingActor("counter", count));
        group.start();

        // Process Start message first
        group.runOnce();

        // Send a message - with same-thread detection, it goes directly to pending
        actorRef.send(new TestMessage(5), null);

        // Process the TestMessage - no sleep needed
        group.runOnce();

        // Count should be 5
        assertEquals(5, count.get());
    }

    /**
     * Critical test: verifies no race condition with same-thread detection.
     *
     * This test would FAIL with a forwarding thread design because
     * the message might not have been forwarded yet when runUntilEmpty() is called.
     * With same-thread detection, messages go directly to pending, so this always works.
     */
    @Test
    public void testGroupSendReceiveNoDelay() {
        AtomicInteger count = new AtomicInteger(0);
        Group group = new Group("test_group");

        ActorRef actorRef = group.add("counter", new CountingActor("counter", count));
        group.start();

        // Process Start message first
        group.runUntilEmpty();

        // Reset count after start
        count.set(0);

        // Critical test: send then immediately runUntilEmpty
        // With forwarding threads, this would race. With same-thread detection, it works.
        for (int i = 0; i < 1000; i++) {
            actorRef.send(new TestMessage(1), null);
            int processed = group.runUntilEmpty();
            assertEquals(1, processed, "Expected 1 message processed on iteration " + i);
        }

        // Should have processed exactly 1000 messages
        assertEquals(1000, count.get());

        group.end();
    }

    /**
     * Test deterministic ordering over many iterations.
     */
    @Test
    public void testGroupDeterministicOrdering() {
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        Group group = new Group("test_group");

        ActorRef actorRef = group.add("tracker", new OrderTrackingActor("tracker", order));
        group.start();

        // Process Start messages
        group.runUntilEmpty();

        // Send and process 100 messages, verifying order each time
        for (int i = 0; i < 100; i++) {
            actorRef.send(new TestMessage(i), null);
            int processed = group.runUntilEmpty();
            assertEquals(1, processed, "Expected 1 message on iteration " + i);
        }

        // Verify all messages processed in order
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            expected.add(i);
        }
        assertEquals(expected, order);

        group.end();
    }

    @Test
    public void testGroupMultipleActors() {
        AtomicInteger count1 = new AtomicInteger(0);
        AtomicInteger count2 = new AtomicInteger(0);
        Group group = new Group("test_group");

        ActorRef ref1 = group.add("actor1", new CountingActor("actor1", count1));
        ActorRef ref2 = group.add("actor2", new CountingActor("actor2", count2));
        group.start();

        // Process Start messages
        group.runUntilEmpty();

        // Send messages to both actors
        ref1.send(new TestMessage(10), null);
        ref2.send(new TestMessage(20), null);
        ref1.send(new TestMessage(5), null);

        // Process all
        int processed = group.runUntilEmpty();
        assertEquals(3, processed);

        assertEquals(15, count1.get());
        assertEquals(20, count2.get());

        group.end();
    }
}

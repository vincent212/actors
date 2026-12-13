package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Manager class.
 */
class ManagerTest {

    /**
     * Actor that records received messages.
     */
    static class RecordingActor extends Actor {
        final List<Message> received = new ArrayList<>();
        ActorRef replyTo;
        CountDownLatch latch;

        public RecordingActor(String name) {
            super(name);
        }

        void on(PingMessage msg) {
            received.add(msg);
            if (replyTo != null) {
                send(replyTo, new PongMessage(msg.getCount()));
            }
            if (latch != null) {
                latch.countDown();
            }
        }

        void on(PongMessage msg) {
            received.add(msg);
            if (latch != null) {
                latch.countDown();
            }
        }
    }

    @Test
    void testSpawn() {
        Manager manager = new Manager("tcp://localhost:5555");

        RecordingActor actor = new RecordingActor("test");
        ActorRef ref = manager.spawn(actor);

        assertNotNull(ref);
        assertEquals("test", ref.getName());
        assertEquals(1, manager.actorCount());
        assertSame(actor, manager.getActor("test"));
    }

    @Test
    void testLocalMessageDelivery() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        RecordingActor receiver = new RecordingActor("receiver");
        receiver.latch = new CountDownLatch(1);
        ActorRef receiverRef = manager.spawn(receiver);

        RecordingActor sender = new RecordingActor("sender");
        manager.spawn(sender);

        // Send message
        sender.send(receiverRef, new PingMessage(42));

        // Run manager in background
        ExecutorService exec = Executors.newSingleThreadExecutor();
        exec.submit(() -> manager.run());

        // Wait for message
        assertTrue(receiver.latch.await(1, TimeUnit.SECONDS));

        manager.stop();
        exec.shutdown();

        assertEquals(1, receiver.received.size());
        assertTrue(receiver.received.get(0) instanceof PingMessage);
        assertEquals(42, ((PingMessage) receiver.received.get(0)).getCount());
    }

    @Test
    void testPingPong() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        RecordingActor ping = new RecordingActor("ping");
        RecordingActor pong = new RecordingActor("pong");

        ping.latch = new CountDownLatch(1);

        ActorRef pingRef = manager.spawn(ping);
        ActorRef pongRef = manager.spawn(pong);

        pong.replyTo = pingRef;

        // Start the ping-pong
        ping.send(pongRef, new PingMessage(1));

        // Run manager
        ExecutorService exec = Executors.newSingleThreadExecutor();
        exec.submit(() -> manager.run());

        // Wait for pong reply
        assertTrue(ping.latch.await(1, TimeUnit.SECONDS));

        manager.stop();
        exec.shutdown();

        // Pong received ping
        assertEquals(1, pong.received.size());
        // Ping received pong
        assertEquals(1, ping.received.size());
        assertTrue(ping.received.get(0) instanceof PongMessage);
    }

    @Test
    void testRunFor() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        RecordingActor actor = new RecordingActor("test");
        actor.latch = new CountDownLatch(5);
        ActorRef ref = manager.spawn(actor);

        // Queue 5 messages
        for (int i = 0; i < 5; i++) {
            actor.send(ref, new PingMessage(i));
        }

        // Wait for all messages to be processed (virtual threads process automatically)
        assertTrue(actor.latch.await(1, TimeUnit.SECONDS));

        // With virtual threads, all messages are processed immediately
        assertEquals(5, actor.received.size());
        assertEquals(0, manager.pendingMessages());

        // Stop actor
        actor.stop();
    }

    @Test
    void testRunOnce() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        RecordingActor actor = new RecordingActor("test");
        actor.latch = new CountDownLatch(2);
        ActorRef ref = manager.spawn(actor);

        actor.send(ref, new PingMessage(1));
        actor.send(ref, new PingMessage(2));

        // Wait for both messages to be processed by virtual thread
        assertTrue(actor.latch.await(1, TimeUnit.SECONDS));

        // With virtual threads, messages are processed automatically
        assertEquals(2, actor.received.size());

        // Stop actor
        actor.stop();
    }
}

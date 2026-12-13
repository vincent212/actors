package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for LocalActorRef.
 */
class LocalActorRefTest {

    /**
     * Test actor that records received messages.
     */
    static class RecordingActor extends Actor {
        final List<Message> received = new ArrayList<>();

        public RecordingActor(String name) {
            super(name);
        }

        void on(PingMessage msg) {
            received.add(msg);
        }
    }

    @Test
    void testGetName() {
        Manager manager = new Manager("tcp://localhost:5555");
        RecordingActor actor = new RecordingActor("test_actor");
        manager.spawn(actor);

        LocalActorRef ref = new LocalActorRef(actor, manager);
        assertEquals("test_actor", ref.getName());
    }

    @Test
    void testGetActor() {
        Manager manager = new Manager("tcp://localhost:5555");
        RecordingActor actor = new RecordingActor("test");
        manager.spawn(actor);

        LocalActorRef ref = new LocalActorRef(actor, manager);
        assertSame(actor, ref.getActor());
    }

    @Test
    void testSendQueuesMessage() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        RecordingActor receiver = new RecordingActor("receiver");
        RecordingActor sender = new RecordingActor("sender");

        manager.spawn(receiver);
        manager.spawn(sender);

        ActorRef receiverRef = new LocalActorRef(receiver, manager);

        // Send message - with virtual threads, it's processed immediately
        receiverRef.send(new PingMessage(42), sender);

        // Wait a bit for virtual thread to process
        Thread.sleep(50);

        // Verify message was received (virtual threads process immediately)
        assertEquals(1, receiver.received.size());
        assertTrue(receiver.received.get(0) instanceof PingMessage);
        assertEquals(42, ((PingMessage) receiver.received.get(0)).getCount());

        // Stop actors
        receiver.stop();
        sender.stop();
    }

    @Test
    void testSendWithNullSender() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        RecordingActor receiver = new RecordingActor("receiver");
        manager.spawn(receiver);

        ActorRef receiverRef = new LocalActorRef(receiver, manager);

        // Send with null sender should work
        receiverRef.send(new PingMessage(1), null);

        // Wait for virtual thread to process
        Thread.sleep(50);

        assertEquals(1, receiver.received.size());

        // Stop actor
        receiver.stop();
    }

    @Test
    void testImplementsActorRef() {
        Manager manager = new Manager("tcp://localhost:5555");
        RecordingActor actor = new RecordingActor("test");
        manager.spawn(actor);

        LocalActorRef ref = new LocalActorRef(actor, manager);

        // Should be assignable to ActorRef
        ActorRef actorRef = ref;
        assertEquals("test", actorRef.getName());
    }
}

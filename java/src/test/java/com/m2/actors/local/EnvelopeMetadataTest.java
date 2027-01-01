package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.remote.DeserializedMessage;
import com.m2.actors.remote.JsonSerializer;
import com.m2.actors.remote.MessageFactory;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for envelope metadata: sentAtNanos, sentAtEpochMillis, traceparent.
 */
class EnvelopeMetadataTest {

    static final String TP_IN = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    static final String TP_CHILD = "00-4bf92f3577b34da6a3ce929d0e0e4736-b7ad6b7169203331-01";

    /** Self-contained test message (record; reflection-based serialization). */
    public record PingMessage(int count) implements Message {
        int getCount() { return count; }
    }

    /** What a handler observed about the message it was processing. */
    record Seen(String actor, long sentAtNanos, long sentAtEpochMillis,
                String traceparent, long mailboxWaitNanos) {}

    /** Records the current envelope and optionally forwards the message. */
    static class RecordingActor extends Actor {
        final BlockingQueue<Seen> seen;
        ActorRef next;
        String overrideTraceparent;

        RecordingActor(String name, BlockingQueue<Seen> seen) {
            super(name);
            this.seen = seen;
        }

        void on(PingMessage msg) {
            Envelope env = currentEnvelope();
            seen.add(new Seen(getName(), env.sentAtNanos(), env.sentAtEpochMillis(),
                              env.traceparent(), currentMailboxWaitNanos()));
            if (overrideTraceparent != null) {
                setOutgoingTraceparent(overrideTraceparent);
            }
            if (next != null) {
                send(next, new PingMessage(msg.getCount() + 1));
            }
        }
    }

    @Test
    void localSendPopulatesFieldsAndPropagatesTraceparent() throws Exception {
        BlockingQueue<Seen> seen = new ArrayBlockingQueue<>(10);
        Manager manager = new Manager("tcp://localhost:0");
        RecordingActor a = new RecordingActor("a", seen);
        RecordingActor b = new RecordingActor("b", seen);
        RecordingActor c = new RecordingActor("c", seen);
        manager.spawn(a);
        ActorRef refB = manager.spawn(b);
        ActorRef refC = manager.spawn(c);
        a.next = refB;          // a forwards to b, inheriting the traceparent
        b.next = refC;          // b forwards to c with an explicit child traceparent
        b.overrideTraceparent = TP_CHILD;

        long beforeNanos = System.nanoTime();
        long beforeMs = System.currentTimeMillis();
        a.post("test", new PingMessage(0), null, TP_IN);

        Seen sa = seen.poll(5, TimeUnit.SECONDS);
        Seen sb = seen.poll(5, TimeUnit.SECONDS);
        Seen sc = seen.poll(5, TimeUnit.SECONDS);
        long afterMs = System.currentTimeMillis();
        manager.stopAllActors();

        assertNotNull(sa);
        assertNotNull(sb);
        assertNotNull(sc);
        assertEquals("a", sa.actor());
        assertEquals("b", sb.actor());
        assertEquals("c", sc.actor());

        for (Seen s : new Seen[] {sa, sb, sc}) {
            assertTrue(s.sentAtNanos() >= beforeNanos, "sentAtNanos stamped at enqueue");
            assertTrue(s.sentAtEpochMillis() >= beforeMs && s.sentAtEpochMillis() <= afterMs,
                       "sentAtEpochMillis is wall clock of the send");
            assertTrue(s.mailboxWaitNanos() >= 0, "mailbox wait is non-negative");
        }
        assertTrue(sb.sentAtNanos() >= sa.sentAtNanos());
        assertTrue(sc.sentAtNanos() >= sb.sentAtNanos());

        assertEquals(TP_IN, sa.traceparent());
        assertEquals(TP_IN, sb.traceparent(), "traceparent inherited by sends from a handler");
        assertEquals(TP_CHILD, sc.traceparent(), "setOutgoingTraceparent overrides");
    }

    @Test
    void sendFromOutsideActorHasNullTraceparent() throws Exception {
        BlockingQueue<Seen> seen = new ArrayBlockingQueue<>(10);
        Manager manager = new Manager("tcp://localhost:0");
        RecordingActor a = new RecordingActor("a", seen);
        ActorRef refA = manager.spawn(a);

        refA.send(new PingMessage(0), null);
        Seen sa = seen.poll(5, TimeUnit.SECONDS);
        manager.stopAllActors();

        assertNotNull(sa);
        assertNull(sa.traceparent());
        assertTrue(sa.sentAtNanos() != 0);
        assertTrue(sa.sentAtEpochMillis() > 0);
        assertNull(a.currentEnvelope(), "no current envelope outside a handler");
        assertEquals(-1, a.currentMailboxWaitNanos());
    }

    @Test
    void wireFieldsSurviveJsonRoundTripAndReachHandler() throws Exception {
        MessageFactory factory = new MessageFactory();
        factory.register("PingMessage", PingMessage.class);
        JsonSerializer serializer = new JsonSerializer(factory);

        long sentAtMs = 1_765_600_000_123L;
        byte[] data = serializer.serialize("src", "tcp://host:1", "a",
                                           new PingMessage(7), sentAtMs, TP_IN);
        String json = new String(data, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"sent_at_ms\":" + sentAtMs));
        assertTrue(json.contains("\"traceparent\":\"" + TP_IN + "\""));

        DeserializedMessage dm = serializer.deserialize(data);
        assertEquals(sentAtMs, dm.sentAtEpochMillis());
        assertEquals(TP_IN, dm.traceparent());
        assertEquals(7, ((PingMessage) dm.message()).getCount());

        // Delivered through the Manager, the fields reach the handler's envelope.
        BlockingQueue<Seen> seen = new ArrayBlockingQueue<>(10);
        Manager manager = new Manager("tcp://localhost:0");
        RecordingActor a = new RecordingActor("a", seen);
        manager.spawn(a);
        manager.deliverRemote(dm.senderActor(), dm.receiver(), dm.message(),
                              dm.sentAtEpochMillis(), dm.traceparent());
        Seen sa = seen.poll(5, TimeUnit.SECONDS);
        manager.stopAllActors();

        assertNotNull(sa);
        assertEquals(sentAtMs, sa.sentAtEpochMillis());
        assertEquals(TP_IN, sa.traceparent());
    }

    @Test
    void legacySerializeOmitsTraceparentAndIncludesSentAt() {
        MessageFactory factory = new MessageFactory();
        factory.register("PingMessage", PingMessage.class);
        JsonSerializer serializer = new JsonSerializer(factory);

        String json = new String(serializer.serialize("s", "tcp://h:1", "r", new PingMessage(1)),
                                 StandardCharsets.UTF_8);
        assertFalse(json.contains("traceparent"));
        assertTrue(json.contains("\"sent_at_ms\":"));
    }

    @Test
    void deserializeToleratesMissingMetadata() {
        MessageFactory factory = new MessageFactory();
        factory.register("PingMessage", PingMessage.class);
        JsonSerializer serializer = new JsonSerializer(factory);

        String legacy = "{\"sender_actor\":\"s\",\"sender_endpoint\":\"tcp://h:1\","
            + "\"receiver\":\"r\",\"message_type\":\"PingMessage\",\"message\":{\"count\":3}}";
        DeserializedMessage dm = serializer.deserialize(legacy.getBytes(StandardCharsets.UTF_8));

        assertNull(dm.sentAtEpochMillis());
        assertNull(dm.traceparent());
        assertEquals(3, ((PingMessage) dm.message()).getCount());
    }
}

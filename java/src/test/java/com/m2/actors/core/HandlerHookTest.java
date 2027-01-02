// tool-spec: spec/tools/handler_hook.md
// Acceptance tests HK-1 to HK-8 of the Kriteron tool spec handler_hook (Rules 1-6): the protected
// beforeHandler/afterHandler hook around every handler invocation of com.m2.actors.core.Actor.
package com.m2.actors.core;

import com.m2.actors.local.Envelope;
import com.m2.actors.local.LocalActorRef;
import com.m2.actors.local.Manager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class HandlerHookTest {

    static final long WAIT_MS = 5_000;

    record Ping(int n) implements Message {}
    record Pong(int n) implements Message {}
    record Unhandled(int n) implements Message {}

    /** One recorded hook call (HK acceptance tests: call, message, envelope, fastSend, error, thread). */
    record Call(String call, Message msg, Envelope envelope, boolean fastSend, Throwable error,
                Thread thread, long seq) {}

    static final AtomicLong SEQ = new AtomicLong();

    /** Records every hook call into a thread-safe list; handlers are declared by subclasses. */
    abstract static class Hooked extends Actor {
        final List<Call> calls = new CopyOnWriteArrayList<>();

        Hooked(String name) { super(name); }

        @Override
        protected void beforeHandler(Message msg, Envelope envelope, boolean fastSend) {
            calls.add(new Call("before", msg, envelope, fastSend, null, Thread.currentThread(),
                               SEQ.incrementAndGet()));
        }

        @Override
        protected void afterHandler(Message msg, Envelope envelope, boolean fastSend, Throwable error) {
            calls.add(new Call("after", msg, envelope, fastSend, error, Thread.currentThread(),
                               SEQ.incrementAndGet()));
        }
    }

    /** on(Ping): records thread, envelope, time and sequence, replies Pong. */
    static class PingActor extends Hooked {
        volatile Thread handlerThread;
        volatile Envelope handlerEnvelope;
        volatile long handlerNanos;
        volatile long handlerSeq;
        volatile Pong sentReply;

        PingActor(String name) { super(name); }

        void on(Ping msg) {
            handlerSeq = SEQ.incrementAndGet();
            handlerThread = Thread.currentThread();
            handlerEnvelope = currentEnvelope();
            handlerNanos = System.nanoTime();
            Pong p = new Pong(msg.n() + 1);
            sentReply = p;
            reply(p);
        }
    }

    /** on(Ping) throws a fixed instance; on(Pong) returns normally. */
    static class ThrowingActor extends Hooked {
        final IllegalStateException boom = new IllegalStateException("boom");

        ThrowingActor(String name) { super(name); }

        void on(Ping msg) { throw boom; }

        void on(Pong msg) { }
    }

    /** HK-7 actor A: mailbox on(Ping) does fastSend to S; on(Pong) is reached by S's fastSend back. */
    static class NestedA extends Hooked {
        volatile ActorRef s;

        NestedA(String name) { super(name); }

        void on(Ping msg) { fastSend(s, new Pong(1)); }

        void on(Pong msg) { }
    }

    /** HK-7 actor S: on(Pong) does fastSend back to A. No hook override. */
    static class NestedS extends Actor {
        volatile ActorRef a;

        NestedS(String name) { super(name); }

        void on(Pong msg) { fastSend(a, new Pong(2)); }
    }

    /** An actor with no handlers and no hook override, used as the sender of mailbox deliveries. */
    static class Sender extends Actor {
        Sender(String name) { super(name); }
    }

    /** HK-8: does not override the hooks. */
    static class PlainActor extends Actor {
        final CountDownLatch handled = new CountDownLatch(1);

        PlainActor(String name) { super(name); }

        void on(Ping msg) {
            reply(new Pong(msg.n() + 1));
            handled.countDown();
        }
    }

    Manager manager;

    @BeforeEach
    void setUp() {
        manager = new Manager("tcp://localhost:5555");
    }

    @AfterEach
    void tearDown() {
        manager.stopAllActors();
        manager.stop();
    }

    static void awaitSize(List<Call> calls, int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (calls.size() < n && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
        assertTrue(calls.size() >= n, "expected " + n + " hook calls within 5 s, got " + calls);
    }

    // HK-1 Mailbox (Rules 1, 2)
    @Test
    void T_HandlerHook_HK1_mailboxBeforeAfterOnActorThread() throws Exception {
        PingActor actor = new PingActor("hk1");
        ActorRef ref = manager.spawn(actor);
        Sender sender = new Sender("hk1-sender");
        manager.spawn(sender);
        Ping ping = new Ping(1);

        sender.send(ref, ping);
        awaitSize(actor.calls, 2);

        assertEquals(2, actor.calls.size());
        Call before = actor.calls.get(0);
        Call after = actor.calls.get(1);
        assertEquals("before", before.call());
        assertEquals("after", after.call());
        for (Call c : List.of(before, after)) {
            assertSame(ping, c.msg());
            assertFalse(c.fastSend());
            assertNull(c.error());
            assertNotNull(c.envelope());
            assertSame(ping, c.envelope().message());
            assertSame(actor.getActorThread(), c.thread());
            assertSame(actor.handlerThread, c.thread());
        }
        assertTrue(before.seq() < actor.handlerSeq, "before recorded before the handler ran");
        assertTrue(actor.handlerSeq < after.seq(), "after recorded after the handler returned");
    }

    // HK-2 fastSend (Rules 1, 2)
    @Test
    void T_HandlerHook_HK2_fastSendBeforeAfterOnCallerThread() {
        PingActor actor = new PingActor("hk2");
        LocalActorRef ref = (LocalActorRef) manager.spawn(actor);
        Ping ping = new Ping(1);

        Optional<Message> reply = ref.fastSend(ping, null);

        Thread testThread = Thread.currentThread();
        assertEquals(2, actor.calls.size());
        Call before = actor.calls.get(0);
        Call after = actor.calls.get(1);
        assertEquals("before", before.call());
        assertEquals("after", after.call());
        for (Call c : List.of(before, after)) {
            assertSame(ping, c.msg());
            assertTrue(c.fastSend());
            assertNull(c.error());
            assertSame(testThread, c.thread());
        }
        assertSame(testThread, actor.handlerThread);
        // Rule 1: the envelope given to both calls is the one currentEnvelope() returns in the handler.
        assertNotNull(actor.handlerEnvelope);
        assertSame(actor.handlerEnvelope, before.envelope());
        assertSame(actor.handlerEnvelope, after.envelope());
        assertSame(ping, actor.handlerEnvelope.message());
        assertTrue(reply.isPresent());
        assertSame(actor.sentReply, reply.get());
    }

    // HK-3 Envelope (Rule 1)
    @Test
    void T_HandlerHook_HK3_envelopeIsCurrentEnvelopeWithTraceAndSentAt() throws Exception {
        PingActor actor = new PingActor("hk3");
        ActorRef ref = manager.spawn(actor);
        Sender sender = new Sender("hk3-sender");
        manager.spawn(sender);
        String tp = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        sender.setOutgoingTraceparent(tp);
        Ping ping = new Ping(1);

        long t0 = System.nanoTime();
        sender.send(ref, ping);
        awaitSize(actor.calls, 2);

        Envelope inHandler = actor.handlerEnvelope;
        assertNotNull(inHandler);
        assertSame(inHandler, actor.calls.get(0).envelope());
        assertSame(inHandler, actor.calls.get(1).envelope());
        assertEquals(tp, inHandler.traceparent());
        assertTrue(t0 <= inHandler.sentAtNanos(), "sentAtNanos not before the send");
        assertTrue(inHandler.sentAtNanos() <= actor.handlerNanos, "sentAtNanos not after the handler read");
    }

    // HK-4 Throw, fastSend (Rules 1, 3)
    @Test
    void T_HandlerHook_HK4_fastSendThrowAfterHandlerGetsErrorExceptionUnchanged() {
        ThrowingActor actor = new ThrowingActor("hk4");
        LocalActorRef ref = (LocalActorRef) manager.spawn(actor);

        RuntimeException e = assertThrows(RuntimeException.class, () -> ref.fastSend(new Ping(1), null));
        assertEquals(RuntimeException.class, e.getClass());
        assertEquals("Handler failed for Ping", e.getMessage());
        assertInstanceOf(InvocationTargetException.class, e.getCause());
        assertSame(actor.boom, e.getCause().getCause());

        assertEquals(2, actor.calls.size());
        assertEquals("before", actor.calls.get(0).call());
        Call after = actor.calls.get(1);
        assertEquals("after", after.call());
        assertSame(actor.boom, after.error());
        assertEquals(1, actor.calls.stream().filter(c -> c.call().equals("after")).count());

        Pong pong = new Pong(1);
        ref.fastSend(pong, null);
        assertEquals(4, actor.calls.size());
        assertEquals("before", actor.calls.get(2).call());
        assertEquals("after", actor.calls.get(3).call());
        assertSame(pong, actor.calls.get(2).msg());
        assertSame(pong, actor.calls.get(3).msg());
        assertTrue(actor.calls.get(2).fastSend());
        assertNull(actor.calls.get(3).error());
    }

    // HK-5 Throw, mailbox (Rules 3, 6)
    @Test
    void T_HandlerHook_HK5_mailboxThrowAfterHandlerGetsErrorThreadEnds() throws Exception {
        ThrowingActor actor = new ThrowingActor("hk5");
        ActorRef ref = manager.spawn(actor);
        Sender sender = new Sender("hk5-sender");
        manager.spawn(sender);

        sender.send(ref, new Ping(1));
        awaitSize(actor.calls, 2);

        Thread t = actor.getActorThread();
        t.join(WAIT_MS);
        assertFalse(t.isAlive(), "actor thread ends within 5 s");
        assertEquals(2, actor.calls.size());
        assertEquals("before", actor.calls.get(0).call());
        Call after = actor.calls.get(1);
        assertEquals("after", after.call());
        assertSame(actor.boom, after.error());
        assertFalse(after.fastSend());
    }

    // HK-6 No handler (Rule 2)
    @Test
    void T_HandlerHook_HK6_noHandlerNoCall() throws Exception {
        PingActor actor = new PingActor("hk6");
        LocalActorRef ref = (LocalActorRef) manager.spawn(actor);
        Sender sender = new Sender("hk6-sender");
        manager.spawn(sender);

        Optional<Message> reply = ref.fastSend(new Unhandled(1), null);
        assertEquals(Optional.empty(), reply);
        assertTrue(actor.calls.isEmpty(), "no call for an unhandled fastSend");

        // Mailbox: an Unhandled, then a Ping as a barrier (FIFO mailbox); only the Ping's pair is recorded.
        Ping barrier = new Ping(2);
        sender.send(ref, new Unhandled(2));
        sender.send(ref, barrier);
        awaitSize(actor.calls, 2);
        assertEquals(2, actor.calls.size());
        for (Call c : actor.calls) {
            assertSame(barrier, c.msg());
        }
    }

    // HK-7 Nested (Rules 1, 2)
    @Test
    void T_HandlerHook_HK7_nestedFastSendOwnPairInsideOuterPair() throws Exception {
        NestedA a = new NestedA("hk7-a");
        NestedS s = new NestedS("hk7-s");
        ActorRef aRef = manager.spawn(a);
        ActorRef sRef = manager.spawn(s);
        a.s = sRef;
        s.a = aRef;
        Sender sender = new Sender("hk7-sender");
        manager.spawn(sender);
        Ping ping = new Ping(1);

        sender.send(aRef, ping);
        awaitSize(a.calls, 4);

        assertEquals(4, a.calls.size());
        Call outerBefore = a.calls.get(0);
        Call innerBefore = a.calls.get(1);
        Call innerAfter = a.calls.get(2);
        Call outerAfter = a.calls.get(3);
        assertEquals("before", outerBefore.call());
        assertFalse(outerBefore.fastSend());
        assertEquals("before", innerBefore.call());
        assertTrue(innerBefore.fastSend());
        assertEquals("after", innerAfter.call());
        assertTrue(innerAfter.fastSend());
        assertEquals("after", outerAfter.call());
        assertFalse(outerAfter.fastSend());
        for (Call c : a.calls) {
            assertSame(a.getActorThread(), c.thread());
        }
        assertSame(innerBefore.envelope(), innerAfter.envelope());
        assertSame(outerBefore.envelope(), outerAfter.envelope());
        assertNotNull(outerBefore.envelope());
        assertSame(ping, outerBefore.envelope().message());
        assertSame(ping, outerBefore.msg());
        assertSame(ping, outerAfter.msg());

        // Same nesting with the outer Ping delivered to A by fastSend from the test thread.
        NestedA a2 = new NestedA("hk7-a2");
        NestedS s2 = new NestedS("hk7-s2");
        LocalActorRef a2Ref = (LocalActorRef) manager.spawn(a2);
        ActorRef s2Ref = manager.spawn(s2);
        a2.s = s2Ref;
        s2.a = a2Ref;
        Ping ping2 = new Ping(2);

        a2Ref.fastSend(ping2, null);

        Thread testThread = Thread.currentThread();
        assertEquals(4, a2.calls.size());
        assertEquals(List.of("before", "before", "after", "after"),
            a2.calls.stream().map(Call::call).toList());
        for (Call c : a2.calls) {
            assertTrue(c.fastSend());
            assertSame(testThread, c.thread());
        }
        Call fOuterBefore = a2.calls.get(0);
        Call fInnerBefore = a2.calls.get(1);
        Call fInnerAfter = a2.calls.get(2);
        Call fOuterAfter = a2.calls.get(3);
        assertNotNull(fOuterBefore.envelope());
        assertSame(fOuterBefore.envelope(), fOuterAfter.envelope());
        assertSame(ping2, fOuterBefore.envelope().message());
        assertSame(fInnerBefore.envelope(), fInnerAfter.envelope());
    }

    // HK-8 Defaults (Rules 1, 5, 6)
    @Test
    void T_HandlerHook_HK8_defaultsAndSignatures() throws Exception {
        PlainActor mailboxActor = new PlainActor("hk8-mailbox");
        ActorRef mailboxRef = manager.spawn(mailboxActor);
        PlainActor fastActor = new PlainActor("hk8-fast");
        LocalActorRef fastRef = (LocalActorRef) manager.spawn(fastActor);
        Sender sender = new Sender("hk8-sender");
        manager.spawn(sender);

        sender.send(mailboxRef, new Ping(1));
        assertTrue(mailboxActor.handled.await(WAIT_MS, TimeUnit.MILLISECONDS));

        Optional<Message> reply = fastRef.fastSend(new Ping(5), null);
        assertEquals(Optional.of(new Pong(6)), reply);

        Method before = Actor.class.getDeclaredMethod("beforeHandler",
            Message.class, Envelope.class, boolean.class);
        Method after = Actor.class.getDeclaredMethod("afterHandler",
            Message.class, Envelope.class, boolean.class, Throwable.class);
        for (Method m : List.of(before, after)) {
            assertTrue(Modifier.isProtected(m.getModifiers()), m + " protected");
            assertFalse(Modifier.isFinal(m.getModifiers()), m + " not final");
            assertEquals(void.class, m.getReturnType(), m + " returns void");
        }

        Method receive = Actor.class.getDeclaredMethod("receive", Message.class);
        Method processForFastSend = Actor.class.getDeclaredMethod("processForFastSend",
            Message.class, Actor.class);
        for (Method m : List.of(receive, processForFastSend)) {
            assertTrue(Modifier.isPublic(m.getModifiers()), m + " public");
            assertFalse(Modifier.isFinal(m.getModifiers()), m + " not final");
        }
    }
}

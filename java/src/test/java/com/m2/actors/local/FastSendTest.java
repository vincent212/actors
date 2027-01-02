package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.core.TestMessages.*;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class FastSendTest {

    static class PingPongActor extends Actor {
        public PingPongActor(String name) { super(name); }

        void on(PingMessage msg) {
            reply(new PongMessage(msg.getCount() + 1));
        }
    }

    static class SilentActor extends Actor {
        public int receivedCount = 0;
        public SilentActor(String name) { super(name); }

        void on(PingMessage msg) { receivedCount++; }
    }

    static class EchoRequest implements Message {
        private final String text;
        public EchoRequest(String text) { this.text = text; }
        public String getText() { return text; }
    }

    static class EchoResponse implements Message {
        private final String echo;
        public EchoResponse(String echo) { this.echo = echo; }
        public String getEcho() { return echo; }
    }

    static class EchoActor extends Actor {
        public EchoActor(String name) { super(name); }
        void on(EchoRequest msg) { reply(new EchoResponse("Echo: " + msg.getText())); }
    }

    @Test
    void testFastSendWithReply() {
        Manager manager = new Manager("tcp://localhost:5555");
        PingPongActor actor1 = new PingPongActor("actor1");
        PingPongActor actor2 = new PingPongActor("actor2");
        manager.spawn(actor1);
        ActorRef ref2 = manager.spawn(actor2);

        Optional<Message> reply = actor1.fastSend(ref2, new PingMessage(5));
        assertTrue(reply.isPresent());
        assertInstanceOf(PongMessage.class, reply.get());
        assertEquals(6, ((PongMessage) reply.get()).getCount());
    }

    @Test
    void testFastSendNoReply() {
        Manager manager = new Manager("tcp://localhost:5555");
        PingPongActor sender = new PingPongActor("sender");
        SilentActor silent = new SilentActor("silent");
        manager.spawn(sender);
        ActorRef silentRef = manager.spawn(silent);

        Optional<Message> reply = sender.fastSend(silentRef, new PingMessage(1));
        assertFalse(reply.isPresent());
        assertEquals(1, silent.receivedCount);
    }

    @Test
    void testFastSendToSelfThrows() {
        Manager manager = new Manager("tcp://localhost:5555");
        PingPongActor actor = new PingPongActor("actor");
        ActorRef ref = manager.spawn(actor);

        assertThrows(IllegalArgumentException.class, () -> actor.fastSend(ref, new PingMessage(1)));
    }

    @Test
    void testAsyncReply() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        EchoActor echoActor = new EchoActor("echo");
        ActorRef echoRef = manager.spawn(echoActor);

        CountDownLatch latch = new CountDownLatch(1);
        String[] receivedEcho = new String[1];

        Actor requester = new Actor("requester") {
            void on(EchoResponse msg) {
                receivedEcho[0] = msg.getEcho();
                latch.countDown();
            }
        };
        manager.spawn(requester);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.submit(manager::run);

        try {
            requester.send(echoRef, new EchoRequest("Hello"));
            assertTrue(latch.await(2, TimeUnit.SECONDS));
            assertEquals("Echo: Hello", receivedEcho[0]);
        } finally {
            manager.stop();
            executor.shutdown();
            executor.awaitTermination(1, TimeUnit.SECONDS);
        }
    }

    @Test
    void testReplyWithoutSenderThrows() {
        Manager manager = new Manager("tcp://localhost:5555");
        Actor badActor = new Actor("bad") {
            void on(PingMessage msg) { reply(new PongMessage(1)); }
        };
        manager.spawn(badActor);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> badActor.receive(new PingMessage()));
        assertInstanceOf(IllegalStateException.class, ex.getCause().getCause());
        assertTrue(ex.getCause().getCause().getMessage().contains("No sender to reply to"));
    }

    @Test
    void testConcurrentFastSend() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        EchoActor echoActor = new EchoActor("echo");
        ActorRef echoRef = manager.spawn(echoActor);

        int threadCount = 10;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        ConcurrentHashMap<Integer, String> results = new ConcurrentHashMap<>();
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    Actor sender = new Actor("sender" + id) {};
                    manager.spawn(sender);
                    startLatch.await();

                    Optional<Message> reply = sender.fastSend(echoRef, new EchoRequest("Request" + id));
                    if (reply.isPresent() && reply.get() instanceof EchoResponse) {
                        results.put(id, ((EchoResponse) reply.get()).getEcho());
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        assertEquals(threadCount, results.size());
        for (int i = 0; i < threadCount; i++) {
            assertEquals("Echo: Request" + i, results.get(i));
        }
        executor.shutdown();
    }

    @Test
    void testReplyToFieldCleared() {
        Manager manager = new Manager("tcp://localhost:5555");
        ActorRef[] replyToCapture = new ActorRef[1];

        Actor actor = new Actor("test") {
            void on(PingMessage msg) {
                replyToCapture[0] = getReplyTo();
                reply(new PongMessage());
            }
        };
        ActorRef actorRef = manager.spawn(actor);

        Actor sender = new Actor("sender") {};
        manager.spawn(sender);

        sender.fastSend(actorRef, new PingMessage());
        assertNotNull(replyToCapture[0]);
        assertNull(actor.getReplyTo());
    }

    @Test
    void testReplyInAsyncMode() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        PingPongActor pingPong = new PingPongActor("pingpong");
        ActorRef pingPongRef = manager.spawn(pingPong);

        CountDownLatch latch = new CountDownLatch(1);
        int[] receivedCount = new int[1];

        Actor sender = new Actor("sender") {
            void on(PongMessage msg) {
                receivedCount[0] = msg.getCount();
                latch.countDown();
            }
        };
        manager.spawn(sender);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.submit(manager::run);

        try {
            sender.send(pingPongRef, new PingMessage(10));
            assertTrue(latch.await(2, TimeUnit.SECONDS));
            assertEquals(11, receivedCount[0]);
        } finally {
            manager.stop();
            executor.shutdown();
            executor.awaitTermination(1, TimeUnit.SECONDS);
        }
    }
}

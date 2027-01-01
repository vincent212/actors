package com.m2.actors.examples;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.local.Manager;


/**
 * Simple local ping-pong example.
 *
 * <pre>
 * mvn package -DskipTests
 * java -cp target/actors-1.0-SNAPSHOT.jar:target/dependency/* \
 *      com.m2.actors.examples.PingPong
 * </pre>
 */
public class PingPong {

    public static class PingMessage implements Message {
        private final int count;
        public PingMessage(int count) { this.count = count; }
        public int getCount() { return count; }
    }

    public static class PongMessage implements Message {
        private final int count;
        public PongMessage(int count) { this.count = count; }
        public int getCount() { return count; }
    }

    public static class PingActor extends Actor {
        private ActorRef pongRef;
        private final int maxPings;

        public PingActor(String name, int maxPings) {
            super(name);
            this.maxPings = maxPings;
        }

        public void setPongRef(ActorRef pongRef) { this.pongRef = pongRef; }

        public void start() {
            System.out.println("[Ping] Starting ping-pong with " + maxPings + " pings");
            send(pongRef, new PingMessage(1));
        }

        void on(PongMessage msg) {
            System.out.println("[Ping] Received pong #" + msg.getCount());
            if (msg.getCount() < maxPings) {
                send(pongRef, new PingMessage(msg.getCount() + 1));
            } else {
                System.out.println("[Ping] Done! Completed " + maxPings + " ping-pongs.");
                getManager().stop();
            }
        }
    }

    public static class PongActor extends Actor {
        private ActorRef pingRef;

        public PongActor(String name) { super(name); }
        public void setPingRef(ActorRef pingRef) { this.pingRef = pingRef; }

        void on(PingMessage msg) {
            System.out.println("[Pong] Received ping #" + msg.getCount());
            send(pingRef, new PongMessage(msg.getCount()));
        }
    }

    public static void main(String[] args) {
        int numPings = args.length > 0 ? Integer.parseInt(args[0]) : 5;

        System.out.println("=== Java Actor Ping-Pong Example ===\n");

        Manager manager = new Manager("tcp://localhost:5555");

        PingActor ping = new PingActor("ping", numPings);
        PongActor pong = new PongActor("pong");

        ActorRef pingRef = manager.spawn(ping);
        ActorRef pongRef = manager.spawn(pong);

        ping.setPongRef(pongRef);
        pong.setPingRef(pingRef);

        ping.start();
        manager.awaitTermination();

        System.out.println("\nDone!");
    }
}

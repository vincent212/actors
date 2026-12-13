package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Group - Single-threaded container for multiple lightweight actors.
 *
 * <p>Use a Group when you have many lightweight actors that don't need
 * separate threads. All actors in a Group run in a SINGLE THREAD,
 * processing messages sequentially.</p>
 *
 * <p>This is required for the deterministic simulation framework where
 * message ordering must be preserved.</p>
 *
 * <h2>Same-Thread Detection</h2>
 * <p>The Group uses same-thread detection to avoid race conditions:</p>
 * <ul>
 *   <li>Messages sent from the run thread go directly to the pending queue</li>
 *   <li>Messages sent from other threads go through the external queue</li>
 *   <li>runOnce() drains the external queue before processing pending</li>
 * </ul>
 *
 * <p>This matches the C++ reference design and eliminates forwarding thread delays.</p>
 *
 * <h2>Example (Non-Coordinated)</h2>
 * <pre>
 * Group group = new Group("my_group");
 * ActorRef ref1 = group.add("actor1", new MyActor("actor1"));
 * ActorRef ref2 = group.add("actor2", new MyActor("actor2"));
 * group.start();
 *
 * // Send messages to actors in the group
 * ref1.send(new MyMessage(), null);
 *
 * // Process all messages
 * group.runUntilEmpty();
 *
 * group.end();
 * </pre>
 */
public class Group {

    private final String name;

    /** Actor name -> actor */
    private final Map<String, Actor> actors = new HashMap<>();

    /** Actor name -> actor ref */
    private final Map<String, GroupActorRef> actorRefs = new HashMap<>();

    /** Shared pending queue (direct access for same-thread sends) */
    private final Deque<GroupEnvelope> pending = new ArrayDeque<>();

    /** External queue (thread-safe, for cross-thread sends) */
    private final ConcurrentLinkedQueue<GroupEnvelope> external = new ConcurrentLinkedQueue<>();

    /** Run thread ID (for same-thread detection) */
    private volatile Thread runThread = null;

    /** Running flag */
    private volatile boolean running = false;

    /**
     * Envelope with destination actor name for Group routing.
     */
    public static class GroupEnvelope {
        private final String destination;
        private final String sender;
        private final Message message;
        private final ActorRef senderRef;

        public GroupEnvelope(String destination, String sender, Message message, ActorRef senderRef) {
            this.destination = destination;
            this.sender = sender;
            this.message = message;
            this.senderRef = senderRef;
        }

        public String destination() { return destination; }
        public String sender() { return sender; }
        public Message message() { return message; }
        public ActorRef senderRef() { return senderRef; }
    }

    /**
     * ActorRef for Group actors with same-thread detection.
     *
     * <p>If current thread == run thread: push directly to pending (no delay)</p>
     * <p>Otherwise: send through external queue (for cross-thread safety)</p>
     */
    public class GroupActorRef implements ActorRef {
        private final String name;
        private final Actor actor;

        GroupActorRef(String name, Actor actor) {
            this.name = name;
            this.actor = actor;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public void send(Message msg, Actor sender) {
            String senderName = sender != null ? sender.getName() : null;
            ActorRef senderRef = sender != null ? getRef(sender.getName()) : null;
            GroupEnvelope env = new GroupEnvelope(name, senderName, msg, senderRef);

            // Same-thread detection: direct to pending if on run thread
            if (Thread.currentThread() == runThread) {
                pending.addLast(env);
            } else {
                external.offer(env);
            }
        }

        @Override
        public Optional<Message> fastSend(Message msg, Actor sender) {
            if (actor == sender) {
                throw new IllegalArgumentException("Cannot fastSend to self");
            }
            return Optional.ofNullable(actor.processForFastSend(msg, sender));
        }

        /**
         * Returns the underlying actor.
         */
        public Actor getActor() {
            return actor;
        }
    }

    /**
     * Creates a new single-threaded Group.
     *
     * @param name The name of this group
     */
    public Group(String name) {
        this.name = name;
    }

    /**
     * Returns the group name.
     */
    public String getName() {
        return name;
    }

    /**
     * Adds an actor to the group.
     *
     * @param name  The actor's name (must be unique within the group)
     * @param actor The actor instance
     * @return An ActorRef for sending messages to the actor
     * @throws IllegalStateException if the group is already running
     * @throws IllegalArgumentException if an actor with this name already exists
     */
    public ActorRef add(String name, Actor actor) {
        if (running) {
            throw new IllegalStateException("Cannot add actors while group is running");
        }
        if (actors.containsKey(name)) {
            throw new IllegalArgumentException("Actor already exists: " + name);
        }

        actors.put(name, actor);
        GroupActorRef ref = new GroupActorRef(name, actor);
        actorRefs.put(name, ref);
        return ref;
    }

    /**
     * Gets an ActorRef by name.
     *
     * @param name The actor name
     * @return The ActorRef, or null if not found
     */
    public ActorRef getRef(String name) {
        return actorRefs.get(name);
    }

    /**
     * Gets all actor names in this group.
     */
    public Set<String> getNames() {
        return Collections.unmodifiableSet(actors.keySet());
    }

    /**
     * Checks if the group is running.
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * Starts the group - initializes all actors.
     *
     * <p>Calls onStart() for each actor and sends Start messages.</p>
     */
    public void start() {
        if (running) {
            throw new IllegalStateException("Group is already running");
        }

        running = true;

        // Initialize actors
        for (Actor actor : actors.values()) {
            // Note: Actor.onStart() is protected, but we need a public init mechanism
            // For now, we'll rely on the Start message pattern
        }

        // Send Start message to all actors (as a simple marker message)
        for (Map.Entry<String, GroupActorRef> entry : actorRefs.entrySet()) {
            // Use runThread detection: if we're already on run thread, direct to pending
            pending.addLast(new GroupEnvelope(
                entry.getKey(),
                null,
                new StartMessage(),
                null
            ));
        }
    }

    /**
     * Simple Start message marker.
     */
    public static class StartMessage implements Message {}

    /**
     * Simple Shutdown message marker.
     */
    public static class ShutdownMessage implements Message {}

    /**
     * Drains external queue into pending (called at start of runOnce).
     */
    private void drainExternalQueue() {
        GroupEnvelope env;
        while ((env = external.poll()) != null) {
            pending.addLast(env);
        }
    }

    /**
     * Dispatches a message to the appropriate actor.
     */
    private void dispatch(GroupEnvelope env) {
        Actor actor = actors.get(env.destination());
        if (actor != null) {
            actor.lockForProcessing();
            try {
                actor.setReplyTo(env.senderRef());
                actor.receive(env.message());
            } finally {
                actor.setReplyTo(null);
                actor.unlockAfterProcessing();
            }
        }
    }

    /**
     * Processes one message (for testing/simulation).
     *
     * <p>Sets runThread so same-thread sends go directly to pending.</p>
     *
     * @return true if a message was processed, false if queue is empty
     */
    public boolean runOnce() {
        // Set run thread for same-thread detection
        runThread = Thread.currentThread();

        // Drain external queue into pending first
        drainExternalQueue();

        // Process one message from pending
        GroupEnvelope env = pending.pollFirst();
        if (env != null) {
            dispatch(env);
            return true;
        }

        return false;
    }

    /**
     * Processes all pending messages without blocking.
     *
     * @return The number of messages processed
     */
    public int runUntilEmpty() {
        int count = 0;
        while (runOnce()) {
            count++;
        }
        return count;
    }

    /**
     * Runs the group's event loop (blocking).
     *
     * <p>Processes messages until shutdown() is called.</p>
     */
    public void run() {
        runThread = Thread.currentThread();

        while (running) {
            // Drain external queue into pending
            drainExternalQueue();

            // Process all pending messages
            GroupEnvelope env;
            while ((env = pending.pollFirst()) != null) {
                dispatch(env);
            }

            // Sleep briefly if no messages
            try {
                Thread.sleep(0, 100_000); // 100 microseconds
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        // Clear run thread
        runThread = null;

        // Drain remaining messages
        drainExternalQueue();
        GroupEnvelope env;
        while ((env = pending.pollFirst()) != null) {
            dispatch(env);
        }
    }

    /**
     * Signals the group to shut down.
     */
    public void shutdown() {
        // Send Shutdown message to all actors
        for (String actorName : actorRefs.keySet()) {
            GroupEnvelope env = new GroupEnvelope(actorName, null, new ShutdownMessage(), null);
            if (Thread.currentThread() == runThread) {
                pending.addLast(env);
            } else {
                external.offer(env);
            }
        }

        running = false;
    }

    /**
     * Cleans up after shutdown.
     */
    public void waitForShutdown() {
        // Process remaining messages
        runUntilEmpty();

        // Call onStop for actors (if accessible)
        // Note: Actor.onStop() is protected, so we rely on Shutdown messages
    }

    /**
     * Shuts down and waits for the group.
     */
    public void end() {
        shutdown();
        waitForShutdown();
    }
}

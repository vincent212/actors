package com.m2.actors.local;

import com.m2.actors.coordination.GroupManagerClient;
import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.remote.RemoteActorRef;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Manager for a group of local actors.
 * Handles message routing and actor lifecycle.
 */
public class Manager {

    private final Map<String, Actor> actors = new ConcurrentHashMap<>();
    private final Map<String, ActorRef> actorRefs = new ConcurrentHashMap<>();
    private final String endpoint;
    private String groupId;
    private volatile boolean running = true;
    private GroupManagerClient coordinator;
    private final AtomicLong localTimestamp = new AtomicLong(0);

    /**
     * Creates a manager with the given ZMQ endpoint.
     *
     * @param endpoint ZMQ endpoint for remote communication (e.g., "tcp://localhost:5555")
     */
    public Manager(String endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a manager with endpoint and group ID for coordinated mode.
     *
     * @param endpoint ZMQ endpoint
     * @param groupId  Group ID for coordination
     */
    public Manager(String endpoint, String groupId) {
        this.endpoint = endpoint;
        this.groupId = groupId;
    }

    /**
     * Spawns an actor and returns a reference to it.
     * Creates a virtual thread for the actor and starts its event loop.
     *
     * @param actor The actor to spawn
     * @return Reference to the spawned actor
     */
    public ActorRef spawn(Actor actor) {
        actor.setManager(this);
        actors.put(actor.getName(), actor);

        // Create and start virtual thread for the actor
        Thread vt = Thread.ofVirtual()
            .name("actor-" + actor.getName())
            .start(actor::runLoop);

        actor.setActorThread(vt);
        ActorRef ref = new LocalActorRef(actor, this);
        actorRefs.put(actor.getName(), ref);
        return ref;
    }

    /**
     * Sends a message from one actor to another.
     * With virtual threads, messages are posted directly to the target actor's mailbox.
     * In coordinated mode, sends PERMISSION_TOKEN for remote actors.
     *
     * @param sender The sending actor
     * @param target The target actor reference
     * @param msg    The message to send
     */
    public void send(Actor sender, ActorRef target, Message msg) {
        System.out.println("[Manager.send] Processing send from " + sender.getName() +
                           " to " + target.getName() + " (target instanceof RemoteActorRef: " +
                           (target instanceof RemoteActorRef) + ")");
        if (target instanceof LocalActorRef) {
            // Local delivery - post directly to actor's mailbox
            target.send(msg, sender);
        } else if (target instanceof RemoteActorRef) {
            // Remote delivery via ZMQ - coordination handled in RemoteActorRef
            RemoteActorRef remoteTarget = (RemoteActorRef) target;
            System.out.println("[Manager.send] Calling RemoteActorRef.send()");
            remoteTarget.send(msg, sender);
        }
    }

    /**
     * Sets the GroupManagerClient for coordinated message delivery.
     */
    public void setCoordinator(GroupManagerClient coordinator) {
        this.coordinator = coordinator;
    }

    /**
     * Returns the GroupManagerClient for coordinated message delivery.
     */
    public GroupManagerClient getCoordinator() {
        return coordinator;
    }

    /**
     * Increments and returns the next local timestamp for coordination.
     */
    public long getNextTimestamp() {
        return localTimestamp.incrementAndGet();
    }

    /**
     * Delivers a message that arrived from a remote actor.
     * In coordinated mode, uses permission protocol for deterministic ordering.
     *
     * @param senderName Name of the remote sender
     * @param receiverName Name of the local receiver
     * @param msg The message
     */
    public void deliverRemote(String senderName, String receiverName, Message msg) {
        deliverRemote(senderName, receiverName, msg, null, null);
    }

    /**
     * Delivers a message that arrived from a remote actor, with wire metadata.
     *
     * @param senderName        Name of the remote sender
     * @param receiverName      Name of the local receiver
     * @param msg               The message
     * @param sentAtEpochMillis Remote sender's wall-clock send time ({@code sent_at_ms}), or null if absent
     * @param traceparent       W3C traceparent from the wire, or null if absent
     */
    public void deliverRemote(String senderName, String receiverName, Message msg,
                              Long sentAtEpochMillis, String traceparent) {
        long sentAtMs = sentAtEpochMillis != null ? sentAtEpochMillis : System.currentTimeMillis();
        Actor target = actors.get(receiverName);
        if (target == null) {
            return;
        }

        if (coordinator != null && groupId != null) {
            // Coordinated mode: use permission protocol
            // FIX: Send TOKEN now when we actually process (not when remote sent it)
            // This prevents deadlock by ensuring TOKEN order matches local processing order
            String senderId = groupId + ".external";
            String recipientId = groupId + "." + receiverName;

            // 1. Send permission token (announces the message)
            long ts = localTimestamp.incrementAndGet();
            String messageType = msg.getClass().getSimpleName();
            coordinator.sendPermissionToken(recipientId, senderId, ts, messageType);

            // 2. Request permission (blocks until granted)
            long sequence = coordinator.requestPermission(recipientId);
            if (sequence < 0) {
                return; // Shutdown
            }

            // 3. Set current sequence for cross-group sends during processing
            target.setCurrentSequence(sequence);

            try {
                // 4. Deliver message
                target.post(senderName, msg, null, sentAtMs, traceparent);
            } finally {
                // 5. Clear current sequence
                target.setCurrentSequence(-1);

                // 6. Signal completion
                coordinator.permissionDone(recipientId, sequence);
            }
        } else {
            // Non-coordinated mode - direct delivery
            target.post(senderName, msg, null, sentAtMs, traceparent);
        }
    }

    /**
     * @deprecated With virtual threads, each actor runs on its own thread.
     * This method is kept for backward compatibility but does nothing.
     * Messages are processed automatically by each actor's virtual thread.
     */
    @Deprecated
    public void run() {
        // No-op: actors run themselves on virtual threads
        while (running) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * @deprecated With virtual threads, this waits for messages to be processed.
     * Use Thread.sleep() or awaitQuiescence() instead in tests.
     *
     * @param maxMessages Ignored (kept for compatibility)
     */
    @Deprecated
    public void runFor(int maxMessages) {
        // Give virtual threads time to process messages
        try {
            Thread.sleep(50 * maxMessages);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @deprecated With virtual threads, messages are processed automatically.
     * This method sleeps briefly to allow processing.
     *
     * @return Always returns true for compatibility
     */
    @Deprecated
    public boolean runOnce() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return true;
    }

    /**
     * Stops the event loop.
     */
    public void stop() {
        running = false;
    }

    /**
     * Blocks until stop() is called.
     * Use this to keep the main thread alive while actors process messages.
     */
    public void awaitTermination() {
        while (running) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Returns the ZMQ endpoint for this manager.
     */
    public String getEndpoint() {
        return endpoint;
    }

    /**
     * Returns the group ID for coordination.
     */
    public String getGroupId() {
        return groupId;
    }

    /**
     * Sets the group ID for coordination.
     */
    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    /**
     * Looks up a local actor by name.
     *
     * @param name The actor name
     * @return The actor, or null if not found
     */
    public Actor getActor(String name) {
        return actors.get(name);
    }

    /**
     * Looks up an ActorRef by name.
     *
     * @param name The actor name
     * @return The ActorRef, or null if not found
     */
    public ActorRef getActorRef(String name) {
        return actorRefs.get(name);
    }

    /**
     * Returns the number of actors in this manager.
     */
    public int actorCount() {
        return actors.size();
    }

    /**
     * Returns the total number of pending messages across all actors.
     */
    public int pendingMessages() {
        return actors.values().stream()
            .mapToInt(Actor::pendingMessages)
            .sum();
    }

    /**
     * Stops all actors gracefully.
     */
    public void stopAllActors() {
        for (Actor actor : actors.values()) {
            actor.stop();
        }
    }
}

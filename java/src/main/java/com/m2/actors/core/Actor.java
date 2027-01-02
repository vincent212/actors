package com.m2.actors.core;

import com.m2.actors.local.BQueue;
import com.m2.actors.local.Envelope;
import com.m2.actors.local.Manager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Base class for all actors.
 *
 * Each actor runs on its own virtual thread and processes messages sequentially.
 * Message handlers are discovered via reflection. Define methods named "on"
 * that take a single Message subclass parameter:
 *
 * <pre>
 * public class MyActor extends Actor {
 *     public MyActor(String name) { super(name); }
 *
 *     void on(PingMessage msg) {
 *         System.out.println("Got ping!");
 *         send(sender, new PongMessage());
 *     }
 *
 *     void on(StopMessage msg) {
 *         // Handle stop
 *     }
 * }
 * </pre>
 */
public abstract class Actor {

    private final String name;
    private Manager manager;
    private final Map<Class<?>, Method> handlers = new HashMap<>();

    // Per-actor mailbox and thread (virtual threads)
    private final BQueue<Envelope> mailbox = new BQueue<>();
    private volatile Thread actorThread;
    private volatile boolean running = true;

    // State for fastSend and reply support
    private final ReentrantLock fastSendLock = new ReentrantLock();
    private ActorRef replyTo;
    private boolean usingFastSend = false;
    private Message replyMessage = null;

    // Current sequence number for coordinated mode (set during message processing)
    private volatile long currentSequence = -1;

    // Envelope metadata for the message currently being processed
    private volatile Envelope currentEnvelope;
    private volatile long currentDequeuedAtNanos;
    // Explicit traceparent for outgoing sends during the current handler (overrides inherited)
    private volatile String outgoingTraceparent;

    /**
     * Creates an actor with the given name.
     * Handler methods are discovered via reflection.
     *
     * @param name Unique name for this actor within its manager
     */
    public Actor(String name) {
        this.name = name;
        discoverHandlers();
    }

    /**
     * Finds all methods named "on" that take a single Message subclass parameter.
     */
    private void discoverHandlers() {
        for (Method m : getClass().getDeclaredMethods()) {
            if (m.getName().equals("on") && m.getParameterCount() == 1) {
                Class<?> paramType = m.getParameterTypes()[0];
                if (Message.class.isAssignableFrom(paramType)) {
                    m.setAccessible(true);
                    handlers.put(paramType, m);
                }
            }
        }
    }

    /**
     * Receives and processes a message.
     * Dispatches to the appropriate handler based on message type.
     *
     * @param msg The message to process
     */
    public void receive(Message msg) {
        Method handler = handlers.get(msg.getClass());
        if (handler != null) {
            // Captured before the call: a nested delivery into this actor clears
            // currentEnvelope and usingFastSend when it ends.
            Envelope envelope = currentEnvelope;
            boolean fastSend = usingFastSend;
            Throwable error = null;
            beforeHandler(msg, envelope, fastSend);
            try {
                handler.invoke(this, msg);
            } catch (Exception e) {
                error = e instanceof InvocationTargetException ? e.getCause() : e;
                throw new RuntimeException(
                    "Handler failed for " + msg.getClass().getSimpleName(), e);
            } finally {
                afterHandler(msg, envelope, fastSend, error);
            }
        }
    }

    /**
     * Called immediately before a handler method runs, on the thread that runs
     * it: the actor's own thread for mailbox delivery, the calling thread for
     * fastSend. Not called for a message with no handler. Default: does nothing.
     * An override must not throw; the framework does not catch an exception
     * thrown here.
     *
     * @param msg      the message being handled
     * @param envelope the envelope of this delivery ({@link #currentEnvelope()})
     * @param fastSend true for delivery through fastSend, false for mailbox delivery
     */
    protected void beforeHandler(Message msg, Envelope envelope, boolean fastSend) {
    }

    /**
     * Called immediately after a handler method returns or throws, on the same
     * thread and with the same {@code envelope} and {@code fastSend} as the
     * matching {@link #beforeHandler}. After it, {@link #receive} throws what it
     * throws without this hook. Default: does nothing. An override must not
     * throw; the framework does not catch an exception thrown here.
     *
     * @param msg      the message being handled
     * @param envelope the envelope of this delivery
     * @param fastSend true for delivery through fastSend, false for mailbox delivery
     * @param error    null if the handler returned, else the throwable the handler threw
     */
    protected void afterHandler(Message msg, Envelope envelope, boolean fastSend, Throwable error) {
    }

    /**
     * Sends a message to another actor.
     *
     * @param target The actor to send to
     * @param msg    The message to send
     */
    public void send(ActorRef target, Message msg) {
        if (manager == null) {
            throw new IllegalStateException("Actor not registered with a manager");
        }
        try {
            java.nio.file.Files.write(
                java.nio.file.Paths.get("/tmp/actor_send_debug.log"),
                ("[Actor.send] " + name + " -> " + target.getName() + " type=" + msg.getClass().getSimpleName() + "\n").getBytes(),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND
            );
        } catch (Exception e) {}
        manager.send(this, target, msg);
    }

    /**
     * Returns this actor's name.
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the full actor ID (group.actor format) if in coordinated mode.
     */
    public String getFullId() {
        if (manager != null && manager.getGroupId() != null) {
            return manager.getGroupId() + "." + name;
        }
        return name;
    }

    /**
     * Sets the manager for this actor.
     * Called by Manager.spawn().
     */
    public void setManager(Manager manager) {
        this.manager = manager;
    }

    /**
     * Returns the manager this actor belongs to.
     */
    public Manager getManager() {
        return manager;
    }

    /**
     * Returns the registered message types this actor can handle.
     */
    public Iterable<Class<?>> getHandledMessageTypes() {
        return handlers.keySet();
    }

    /**
     * Reply to the current message sender.
     * For fastSend: stores the reply for synchronous return.
     * For async send: sends message to the sender's mailbox.
     *
     * @param msg The reply message
     * @throws IllegalStateException if no sender to reply to
     */
    public void reply(Message msg) {
        if (usingFastSend) {
            replyMessage = msg;
        } else {
            if (replyTo == null) {
                throw new IllegalStateException("No sender to reply to");
            }
            send(replyTo, msg);
        }
    }

    /**
     * Sends a message synchronously to another actor and waits for reply.
     * Handler runs in this actor's thread (caller's thread).
     *
     * @param target The actor to send to
     * @param msg    The message to send
     * @return The reply message, or empty if no reply
     * @throws UnsupportedOperationException if target is a remote actor
     */
    public Optional<Message> fastSend(ActorRef target, Message msg) {
        if (manager == null) {
            throw new IllegalStateException("Actor not registered with a manager");
        }
        return target.fastSend(msg, this);
    }

    /**
     * Process a message synchronously (for fastSend).
     * Runs in the caller's thread with fastSend lock held.
     *
     * @param msg    The message to process
     * @param sender The sending actor
     * @return The reply message, or null if no reply
     */
    public Message processForFastSend(Message msg, Actor sender) {
        fastSendLock.lock();
        try {
            usingFastSend = true;
            replyMessage = null;
            replyTo = sender != null ? new com.m2.actors.local.LocalActorRef(sender, sender.getManager()) : null;
            beginEnvelope(new Envelope(
                sender != null ? sender.getName() : null, getName(), msg, replyTo,
                sender != null ? sender.outgoingTraceparent() : null));
            receive(msg);
            return replyMessage;
        } finally {
            endEnvelope();
            usingFastSend = false;
            replyMessage = null;
            replyTo = null;
            fastSendLock.unlock();
        }
    }

    /**
     * Acquire fastSend lock (used by Manager for regular message processing).
     */
    public void lockForProcessing() {
        fastSendLock.lock();
    }

    /**
     * Release fastSend lock.
     */
    public void unlockAfterProcessing() {
        fastSendLock.unlock();
    }

    /**
     * Set the reply-to reference before processing a message.
     * Called by Manager.processEnvelope().
     */
    public void setReplyTo(ActorRef replyTo) {
        this.replyTo = replyTo;
    }

    /**
     * Get the reply-to reference for the current message.
     */
    public ActorRef getReplyTo() {
        return replyTo;
    }

    /**
     * Main event loop for the actor. Runs on the actor's virtual thread.
     * Processes messages from the mailbox until stopped.
     */
    public void runLoop() {
        onStart();
        try {
            while (running) {
                Envelope env = mailbox.pop();
                // Skip null envelopes or envelopes with null messages (used by stop() to wake up)
                if (env != null && env.message() != null && running) {
                    processEnvelope(env);
                }
            }
        } finally {
            onStop();
        }
    }

    /**
     * Processes a single envelope (called by runLoop or Manager for compatibility).
     */
    private void processEnvelope(Envelope env) {
        lockForProcessing();
        try {
            setReplyTo(env.senderRef());
            beginEnvelope(env);
            receive(env.message());
        } finally {
            endEnvelope();
            setReplyTo(null);
            unlockAfterProcessing();
        }
    }

    /**
     * Posts a message directly to this actor's mailbox.
     * Called by LocalActorRef.send().
     *
     * @param sender  Sender name (for logging/debugging)
     * @param msg     The message to deliver
     * @param senderRef Reference to the sender (for reply)
     */
    public void post(String sender, Message msg, ActorRef senderRef) {
        mailbox.push(new Envelope(sender, getName(), msg, senderRef));
    }

    /**
     * Posts a message with a W3C traceparent to this actor's mailbox.
     * The envelope is stamped with the current nanoTime and wall-clock time.
     *
     * @param traceparent W3C traceparent value, may be null
     */
    public void post(String sender, Message msg, ActorRef senderRef, String traceparent) {
        mailbox.push(new Envelope(sender, getName(), msg, senderRef, traceparent));
    }

    /**
     * Posts a message whose wall-clock send time is already known (e.g. carried
     * over the wire as {@code sent_at_ms}). {@code sentAtNanos} is still taken
     * locally at enqueue, so mailbox wait is measured on this JVM's clock.
     */
    public void post(String sender, Message msg, ActorRef senderRef,
                     long sentAtEpochMillis, String traceparent) {
        mailbox.push(new Envelope(sender, getName(), msg, senderRef,
                                  System.nanoTime(), sentAtEpochMillis, traceparent));
    }

    // ---- Envelope metadata -------------------------------------------------

    private void beginEnvelope(Envelope env) {
        currentDequeuedAtNanos = System.nanoTime();
        currentEnvelope = env;
        outgoingTraceparent = null;
    }

    private void endEnvelope() {
        currentEnvelope = null;
        outgoingTraceparent = null;
    }

    /**
     * Returns the envelope of the message currently being processed, or null
     * when called outside a handler. Read-only; use it in an {@code on(Msg)}
     * handler to get {@link Envelope#sentAtNanos()},
     * {@link Envelope#sentAtEpochMillis()} and {@link Envelope#traceparent()}.
     */
    public Envelope currentEnvelope() {
        return currentEnvelope;
    }

    /**
     * Nanoseconds the current message waited in the mailbox (dequeue time minus
     * {@link Envelope#sentAtNanos()}), or -1 when called outside a handler.
     * For fastSend this is ~0 since there is no mailbox.
     */
    public long currentMailboxWaitNanos() {
        Envelope env = currentEnvelope;
        if (env == null) {
            return -1;
        }
        return currentDequeuedAtNanos - env.sentAtNanos();
    }

    /**
     * Sets the traceparent attached to messages this actor sends for the rest of
     * the current handler (e.g. after starting a child span). Cleared when the
     * handler returns. Pass null to fall back to the inherited value.
     */
    public void setOutgoingTraceparent(String traceparent) {
        this.outgoingTraceparent = traceparent;
    }

    /**
     * The traceparent attached to messages this actor sends: the value set via
     * {@link #setOutgoingTraceparent(String)} if any, else the traceparent of the
     * message currently being processed, else null.
     */
    public String outgoingTraceparent() {
        String explicit = outgoingTraceparent;
        if (explicit != null) {
            return explicit;
        }
        Envelope env = currentEnvelope;
        return env != null ? env.traceparent() : null;
    }

    /**
     * Stops the actor's event loop gracefully.
     */
    public void stop() {
        running = false;
        mailbox.push(new Envelope(null, getName(), null, null)); // Wake up if blocked
    }

    /**
     * Lifecycle hook called when actor starts (before processing messages).
     * Override to perform initialization.
     */
    protected void onStart() {
        // Default: do nothing
    }

    /**
     * Lifecycle hook called when actor stops (after all messages processed).
     * Override to perform cleanup.
     */
    protected void onStop() {
        // Default: do nothing
    }

    /**
     * Sets the actor's virtual thread reference.
     * Called by Manager.spawn().
     */
    public void setActorThread(Thread thread) {
        this.actorThread = thread;
    }

    /**
     * Returns the actor's virtual thread.
     */
    public Thread getActorThread() {
        return actorThread;
    }

    /**
     * Returns the number of pending messages in this actor's mailbox.
     */
    public int pendingMessages() {
        return mailbox.size();
    }

    /**
     * Sets the current sequence number for coordinated mode.
     * Called by Manager when processing a coordinated message.
     */
    public void setCurrentSequence(long sequence) {
        this.currentSequence = sequence;
    }

    /**
     * Gets the current sequence number for coordinated mode.
     * Returns -1 if not processing a coordinated message.
     */
    public long getCurrentSequence() {
        return currentSequence;
    }
}

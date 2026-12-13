package com.m2.actors.local;

import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;

/**
 * Envelope wrapping a message with sender and receiver information.
 *
 * <p>Besides routing information, an envelope carries metadata recorded at
 * send/enqueue time:
 * <ul>
 *   <li>{@link #sentAtNanos()} - {@code System.nanoTime()} when the envelope was
 *       created (i.e. at enqueue into the receiver's mailbox). Monotonic; use it
 *       to measure mailbox wait. Only meaningful within one JVM.</li>
 *   <li>{@link #sentAtEpochMillis()} - wall-clock time of the send, for logs.
 *       For messages that arrived over ZMQ this is the remote sender's
 *       {@code sent_at_ms} when present, else the local enqueue time.</li>
 *   <li>{@link #traceparent()} - W3C Trace Context {@code traceparent} header
 *       value, or {@code null} if the send was not part of a trace.</li>
 * </ul>
 * A handler reads the envelope of the message it is processing with
 * {@link com.m2.actors.core.Actor#currentEnvelope()}.
 */
public class Envelope {
    private final String sender;
    private final String receiver;
    private final Message message;
    private final ActorRef senderRef;
    private final long sentAtNanos;
    private final long sentAtEpochMillis;
    private final String traceparent;

    public Envelope(String sender, String receiver, Message message) {
        this(sender, receiver, message, null);
    }

    public Envelope(String sender, String receiver, Message message, ActorRef senderRef) {
        this(sender, receiver, message, senderRef, null);
    }

    /**
     * Creates an envelope stamped with the current monotonic and wall-clock time.
     *
     * @param traceparent W3C traceparent value, may be null
     */
    public Envelope(String sender, String receiver, Message message, ActorRef senderRef,
                    String traceparent) {
        this(sender, receiver, message, senderRef,
             System.nanoTime(), System.currentTimeMillis(), traceparent);
    }

    /**
     * Creates an envelope with explicit metadata.
     */
    public Envelope(String sender, String receiver, Message message, ActorRef senderRef,
                    long sentAtNanos, long sentAtEpochMillis, String traceparent) {
        this.sender = sender;
        this.receiver = receiver;
        this.message = message;
        this.senderRef = senderRef;
        this.sentAtNanos = sentAtNanos;
        this.sentAtEpochMillis = sentAtEpochMillis;
        this.traceparent = traceparent;
    }

    public String sender() {
        return sender;
    }

    public String receiver() {
        return receiver;
    }

    public Message message() {
        return message;
    }

    public ActorRef senderRef() {
        return senderRef;
    }

    /** {@code System.nanoTime()} at enqueue (monotonic, same-JVM only). */
    public long sentAtNanos() {
        return sentAtNanos;
    }

    /** Wall-clock send time in milliseconds since the epoch. */
    public long sentAtEpochMillis() {
        return sentAtEpochMillis;
    }

    /** W3C Trace Context traceparent value, or null. */
    public String traceparent() {
        return traceparent;
    }
}

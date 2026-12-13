package com.m2.actors.remote;

import com.m2.actors.core.Message;

/**
 * Container for a deserialized message with routing information.
 */
public class DeserializedMessage {
    private final String senderActor;
    private final String senderEndpoint;
    private final String receiver;
    private final String messageType;
    private final Message message;
    private final Long sentAtEpochMillis;
    private final String traceparent;

    public DeserializedMessage(String senderActor, String senderEndpoint,
                               String receiver, String messageType, Message message) {
        this(senderActor, senderEndpoint, receiver, messageType, message, null, null);
    }

    public DeserializedMessage(String senderActor, String senderEndpoint,
                               String receiver, String messageType, Message message,
                               Long sentAtEpochMillis, String traceparent) {
        this.sentAtEpochMillis = sentAtEpochMillis;
        this.traceparent = traceparent;
        this.senderActor = senderActor;
        this.senderEndpoint = senderEndpoint;
        this.receiver = receiver;
        this.messageType = messageType;
        this.message = message;
    }

    public String senderActor() {
        return senderActor;
    }

    public String senderEndpoint() {
        return senderEndpoint;
    }

    public String receiver() {
        return receiver;
    }

    public String messageType() {
        return messageType;
    }

    public Message message() {
        return message;
    }

    /** Sender's wall-clock send time from {@code sent_at_ms}, or null if the field was absent. */
    public Long sentAtEpochMillis() {
        return sentAtEpochMillis;
    }

    /** W3C traceparent from the {@code traceparent} field, or null if absent. */
    public String traceparent() {
        return traceparent;
    }
}

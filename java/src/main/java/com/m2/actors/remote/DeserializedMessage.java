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

    public DeserializedMessage(String senderActor, String senderEndpoint,
                               String receiver, String messageType, Message message) {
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
}

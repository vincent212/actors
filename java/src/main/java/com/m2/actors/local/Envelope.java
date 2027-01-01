package com.m2.actors.local;

import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;

/**
 * Envelope wrapping a message with sender and receiver information.
 */
public class Envelope {
    private final String sender;
    private final String receiver;
    private final Message message;
    private final ActorRef senderRef;

    public Envelope(String sender, String receiver, Message message) {
        this(sender, receiver, message, null);
    }

    public Envelope(String sender, String receiver, Message message, ActorRef senderRef) {
        this.sender = sender;
        this.receiver = receiver;
        this.message = message;
        this.senderRef = senderRef;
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
}

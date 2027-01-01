package com.m2.actors.core;

import java.util.Optional;

/**
 * Reference to an actor that can receive messages.
 * ActorRef abstracts whether the actor is local or remote.
 */
public interface ActorRef {

    /**
     * Returns the actor's name.
     */
    String getName();

    /**
     * Sends a message to this actor.
     *
     * @param msg    The message to send
     * @param sender The actor sending the message
     */
    void send(Message msg, Actor sender);

    /**
     * Sends a message synchronously and waits for a reply.
     * Handler runs in caller's thread (for local actors).
     *
     * @param msg    The message to send
     * @param sender The actor sending the message
     * @return The reply message, or empty if no reply
     * @throws UnsupportedOperationException if not supported (e.g., remote actors)
     */
    Optional<Message> fastSend(Message msg, Actor sender);
}

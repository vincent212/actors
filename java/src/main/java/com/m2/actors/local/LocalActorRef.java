package com.m2.actors.local;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;

import java.util.Optional;

/**
 * Reference to a local actor within the same Manager.
 */
public class LocalActorRef implements ActorRef {

    private final Actor actor;
    private final Manager manager;

    /**
     * Creates a reference to a local actor.
     *
     * @param actor   The actor this reference points to
     * @param manager The manager containing the actor
     */
    public LocalActorRef(Actor actor, Manager manager) {
        this.actor = actor;
        this.manager = manager;
    }

    @Override
    public String getName() {
        return actor.getName();
    }

    @Override
    public void send(Message msg, Actor sender) {
        // Post directly to the actor's mailbox (virtual threads model)
        ActorRef senderRef = sender != null ? new LocalActorRef(sender, manager) : null;
        actor.post(
            sender != null ? sender.getName() : null,
            msg,
            senderRef,
            sender != null ? sender.outgoingTraceparent() : null
        );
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

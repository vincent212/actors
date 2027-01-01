package com.m2.actors.remote;

import com.m2.actors.coordination.GroupManagerClient;
import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.local.Manager;

import java.util.Optional;

/**
 * Reference to an actor in a remote process.
 * Messages are sent via ZeroMQ with JSON serialization.
 */
public class RemoteActorRef implements ActorRef {

    private final String name;
    private final String endpoint;
    private final ZmqSender sender;
    private final JsonSerializer serializer;

    /**
     * Creates a reference to a remote actor.
     *
     * @param name       Actor name
     * @param endpoint   ZMQ endpoint of the remote manager
     * @param sender     ZMQ sender for message delivery
     * @param serializer JSON serializer
     */
    public RemoteActorRef(String name, String endpoint,
                          ZmqSender sender, JsonSerializer serializer) {
        this.name = name;
        this.endpoint = endpoint;
        this.sender = sender;
        this.serializer = serializer;
    }

    @Override
    public String getName() {
        return name;
    }

    /**
     * Returns the remote endpoint.
     */
    public String getEndpoint() {
        return endpoint;
    }

    @Override
    public void send(Message msg, Actor senderActor) {
        String senderName = senderActor != null ? senderActor.getName() : "unknown";
        String senderEndpoint = senderActor != null && senderActor.getManager() != null
            ? senderActor.getManager().getEndpoint()
            : "";

        // Extract local actor name for ZMQ routing (strip "group." prefix if present)
        // name might be "sim_group.Timer" for coordination, but ZMQ needs just "Timer"
        String zmqReceiverName = name;
        if (name.contains(".")) {
            zmqReceiverName = name.substring(name.lastIndexOf('.') + 1);
        }

        // FIX: Do NOT send TOKEN here - receiving group will send it when processing
        // This prevents deadlock from token queue mismatch where coordinator expects
        // requests in TOKEN order but receiving group processes internal messages first
        System.out.println("[RemoteActorRef] Sending remote message from " + senderName +
                           " to " + name + " (TOKEN will be sent by receiver when processing)");

        // Send ZMQ message using LOCAL actor name (without group prefix)
        // Receiver will handle coordination when it actually processes the message
        String traceparent = senderActor != null ? senderActor.outgoingTraceparent() : null;
        byte[] data = serializer.serialize(senderName, senderEndpoint, zmqReceiverName, msg,
                                           System.currentTimeMillis(), traceparent);
        sender.send(endpoint, data);
    }

    @Override
    public Optional<Message> fastSend(Message msg, Actor sender) {
        throw new UnsupportedOperationException(
            "fastSend is not supported for remote actors"
        );
    }
}

package com.m2.actors.coordination;

import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Client for communicating with the C++ GroupManager coordinator.
 * Uses binary protocol matching C++ actors/cpp/include/actors/coordination/messages.hpp.
 *
 * <p>This enables deterministic simulation by coordinating actor execution order
 * across multiple processes and languages.</p>
 */
public class GroupManagerClient implements AutoCloseable {

    // Message types from C++ messages.hpp
    private static final byte REGISTER_GROUP = 1;
    private static final byte REGISTER_ACTOR = 2;
    private static final byte REGISTER_ACK = 3;
    private static final byte REGISTER_NACK = 4;
    private static final byte PERMISSION_TOKEN = 10;
    private static final byte PERMISSION_REQUEST = 11;
    private static final byte PERMISSION_GRANT = 12;
    private static final byte PERMISSION_WAIT = 13;
    private static final byte PERMISSION_DONE = 14;
    private static final byte SHUTDOWN_REQUEST = 20;
    private static final byte SHUTDOWN = 21;
    private static final byte SHUTDOWN_ACK = 22;

    private final ZMQ.Socket dealer;
    private final String groupId;
    private boolean registered = false;

    /**
     * Creates a client for the GroupManager.
     *
     * @param context             ZMQ context
     * @param coordinatorEndpoint Endpoint of the GroupManager (e.g., "tcp://localhost:5555")
     * @param groupId             Unique group identifier
     */
    public GroupManagerClient(ZContext context, String coordinatorEndpoint, String groupId) {
        this.dealer = context.createSocket(SocketType.DEALER);
        dealer.setIdentity(groupId.getBytes(StandardCharsets.UTF_8));
        dealer.connect(coordinatorEndpoint);
        this.groupId = groupId;
    }

    /**
     * Registers this group with the GroupManager.
     *
     * @throws RuntimeException if registration fails
     */
    public void registerGroup() {
        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(REGISTER_GROUP);
        writeString(buf, groupId);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        // Receive response: empty delimiter frame, then data
        dealer.recv(); // Empty delimiter
        byte[] resp = dealer.recv();
        if (resp[0] == REGISTER_NACK) {
            String reason = readStringAt(resp, 1);
            throw new RuntimeException("Group registration failed: " + reason);
        }
        if (resp[0] != REGISTER_ACK) {
            throw new RuntimeException("Unexpected response: " + resp[0]);
        }
        registered = true;
    }

    /**
     * Registers an actor within this group.
     *
     * @param actorId Local actor identifier (will become groupId.actorId)
     * @throws RuntimeException if registration fails
     */
    public void registerActor(String actorId) {
        if (!registered) {
            throw new IllegalStateException("Group must be registered first");
        }

        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(REGISTER_ACTOR);
        writeString(buf, groupId);
        writeString(buf, actorId);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        // Receive response: empty delimiter frame, then data
        dealer.recv(); // Empty delimiter
        byte[] resp = dealer.recv();
        if (resp[0] == REGISTER_NACK) {
            String reason = readStringAt(resp, 1);
            throw new RuntimeException("Actor registration failed: " + reason);
        }
        if (resp[0] != REGISTER_ACK) {
            throw new RuntimeException("Unexpected response: " + resp[0]);
        }
    }

    /**
     * Sends a permission token to the GroupManager.
     * Call this before delivering a message to an actor.
     *
     * @param recipientId Full actor ID (group.actor) of the message recipient
     * @param senderId    Full actor ID of the message sender
     * @param timestamp   Logical timestamp
     * @param messageType Message type name for tracing (e.g., "NewOrder")
     */
    public void sendPermissionToken(String recipientId, String senderId, long timestamp, String messageType) {
        ByteBuffer buf = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(PERMISSION_TOKEN);
        writeString(buf, recipientId);
        writeString(buf, senderId);
        buf.putLong(timestamp);
        writeString(buf, messageType != null ? messageType : "");

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);
    }

    /**
     * Sends a permission token to the GroupManager (without message type).
     * @deprecated Use {@link #sendPermissionToken(String, String, long, String)} instead
     */
    @Deprecated
    public void sendPermissionToken(String recipientId, String senderId, long timestamp) {
        sendPermissionToken(recipientId, senderId, timestamp, "");
    }

    /**
     * Requests permission to execute an actor.
     *
     * @param actorId Full actor ID (group.actor)
     * @return Sequence number if granted, -1 if must wait
     */
    public long requestPermission(String actorId) {
        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(PERMISSION_REQUEST);
        writeString(buf, actorId);
        writeString(buf, groupId);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        // Loop until we get GRANT (may receive WAIT first)
        while (true) {
            dealer.recv(); // Empty delimiter
            byte[] resp = dealer.recv();
            if (resp[0] == PERMISSION_GRANT) {
                ByteBuffer rb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
                rb.get(); // skip msg type
                readString(rb); // skip actor_id
                return rb.getLong(); // sequence number
            } else if (resp[0] == PERMISSION_WAIT) {
                continue; // Not at head of queue - keep waiting
            } else if (resp[0] == SHUTDOWN) {
                return -2; // Shutdown in progress
            }
            throw new RuntimeException("Unexpected response: " + resp[0]);
        }
    }

    /**
     * Notifies GroupManager that actor finished processing.
     *
     * @param actorId  Full actor ID
     * @param sequence Sequence number from requestPermission()
     */
    public void permissionDone(String actorId, long sequence) {
        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(PERMISSION_DONE);
        writeString(buf, actorId);
        buf.putLong(sequence);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);
    }

    /**
     * Requests coordinated shutdown.
     *
     * @param reason Reason for shutdown
     */
    public void requestShutdown(String reason) {
        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(SHUTDOWN_REQUEST);
        writeString(buf, groupId);
        writeString(buf, reason);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);
    }

    /**
     * Sends shutdown acknowledgment.
     */
    public void sendShutdownAck() {
        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(SHUTDOWN_ACK);
        writeString(buf, groupId);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        dealer.send(new byte[0], ZMQ.SNDMORE);
        dealer.send(Arrays.copyOf(buf.array(), buf.position()), 0);
    }

    /**
     * Returns the group ID.
     */
    public String getGroupId() {
        return groupId;
    }

    /**
     * Returns true if the group is registered.
     */
    public boolean isRegistered() {
        return registered;
    }

    private void writeString(ByteBuffer buf, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        buf.putInt(bytes.length);
        buf.put(bytes);
    }

    private String readString(ByteBuffer buf) {
        int len = buf.getInt();
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private String readStringAt(byte[] data, int offset) {
        ByteBuffer buf = ByteBuffer.wrap(data, offset, data.length - offset)
            .order(ByteOrder.LITTLE_ENDIAN);
        return readString(buf);
    }

    @Override
    public void close() {
        dealer.close();
    }
}

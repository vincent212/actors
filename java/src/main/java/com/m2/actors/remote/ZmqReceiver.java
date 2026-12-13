package com.m2.actors.remote;

import com.m2.actors.local.Manager;
import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

/**
 * ZeroMQ receiver for remote actor communication.
 * Uses a PULL socket to receive messages from remote senders.
 */
public class ZmqReceiver implements Runnable, AutoCloseable {

    private final ZMQ.Socket socket;
    private final Manager manager;
    private final JsonSerializer serializer;
    private volatile boolean running = true;

    /**
     * Creates a receiver that listens on the given endpoint.
     *
     * @param context      ZMQ context
     * @param bindEndpoint Endpoint to bind to (e.g., "tcp://*:5555")
     * @param manager      Manager to deliver messages to
     * @param serializer   Serializer for message deserialization
     */
    public ZmqReceiver(ZContext context, String bindEndpoint,
                       Manager manager, JsonSerializer serializer) {
        this.socket = context.createSocket(SocketType.PULL);
        socket.bind(bindEndpoint);
        this.manager = manager;
        this.serializer = serializer;
    }

    @Override
    public void run() {
        while (running) {
            byte[] data = socket.recv(ZMQ.DONTWAIT);
            if (data != null) {
                try {
                    DeserializedMessage dm = serializer.deserialize(data);
                    manager.deliverRemote(
                        dm.senderActor(),
                        dm.receiver(),
                        dm.message(),
                        dm.sentAtEpochMillis(),
                        dm.traceparent()
                    );
                } catch (Exception e) {
                    System.err.println("Failed to process remote message: " + e.getMessage());
                    e.printStackTrace();
                }
            } else {
                // No message available, sleep briefly
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * Stops the receiver loop.
     */
    public void stop() {
        running = false;
    }

    @Override
    public void close() {
        stop();
        socket.close();
    }
}

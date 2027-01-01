package com.m2.actors.remote;

import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ZeroMQ sender for remote actor communication.
 * Uses PUSH sockets for one-way message delivery.
 */
public class ZmqSender implements AutoCloseable {

    private final ZContext context;
    private final Map<String, ZMQ.Socket> sockets = new ConcurrentHashMap<>();
    private final boolean ownsContext;

    /**
     * Creates a sender with a new ZMQ context.
     */
    public ZmqSender() {
        this.context = new ZContext();
        this.ownsContext = true;
    }

    /**
     * Creates a sender using an existing ZMQ context.
     *
     * @param context Existing ZMQ context
     */
    public ZmqSender(ZContext context) {
        this.context = context;
        this.ownsContext = false;
    }

    /**
     * Sends data to the specified endpoint.
     * Creates and caches PUSH sockets as needed.
     *
     * @param endpoint ZMQ endpoint (e.g., "tcp://localhost:5555")
     * @param data     Data to send
     */
    public void send(String endpoint, byte[] data) {
        ZMQ.Socket socket = sockets.computeIfAbsent(endpoint, ep -> {
            ZMQ.Socket s = context.createSocket(SocketType.PUSH);
            s.connect(ep);
            return s;
        });
        socket.send(data);
    }

    /**
     * Closes a specific socket.
     *
     * @param endpoint The endpoint to disconnect from
     */
    public void disconnect(String endpoint) {
        ZMQ.Socket socket = sockets.remove(endpoint);
        if (socket != null) {
            socket.close();
        }
    }

    @Override
    public void close() {
        for (ZMQ.Socket socket : sockets.values()) {
            socket.close();
        }
        sockets.clear();
        if (ownsContext) {
            context.close();
        }
    }
}

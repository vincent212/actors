package com.m2.actors.registry;

import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Client for the C++ GlobalRegistry actor discovery service.
 * Uses binary protocol matching C++ actors/cpp/include/actors/coordination/messages.hpp.
 *
 * <p>Enables cross-language actor discovery by registering managers and looking up
 * actor endpoints.</p>
 */
public class GlobalRegistryClient implements AutoCloseable {

    // Message types from C++ messages.hpp
    private static final byte REGISTER_MANAGER = 30;
    private static final byte UNREGISTER_MANAGER = 31;
    private static final byte LOOKUP_ACTOR = 32;
    private static final byte LOOKUP_RESULT = 33;
    private static final byte HEARTBEAT = 34;
    private static final byte HEARTBEAT_ACK = 35;

    private final ZMQ.Socket socket;
    private final ScheduledExecutorService heartbeatExecutor;
    private final Map<String, LookupResult> cache = new ConcurrentHashMap<>();
    private String managerId;
    private volatile boolean registered = false;

    /**
     * Creates a client for the GlobalRegistry.
     *
     * @param context          ZMQ context
     * @param registryEndpoint Endpoint of the GlobalRegistry (e.g., "tcp://localhost:5556")
     */
    public GlobalRegistryClient(ZContext context, String registryEndpoint) {
        this.socket = context.createSocket(SocketType.DEALER);
        socket.setReceiveTimeOut(5000); // 5 second timeout
        socket.connect(registryEndpoint);
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "GlobalRegistry-Heartbeat");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Registers a manager with the GlobalRegistry.
     *
     * @param managerId Unique manager identifier
     * @param endpoint  ZMQ endpoint where this manager receives messages
     * @param actors    List of actor names in this manager
     */
    public synchronized void registerManager(String managerId, String endpoint, List<String> actors) {
        this.managerId = managerId;

        ByteBuffer buf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(REGISTER_MANAGER);
        writeString(buf, managerId);
        writeString(buf, endpoint);
        buf.putInt(actors.size());
        for (String actor : actors) {
            writeString(buf, actor);
        }

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        socket.send(new byte[0], ZMQ.SNDMORE);
        socket.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        // Receive response: empty delimiter frame, then data
        socket.recv(); // Empty delimiter
        byte[] resp = socket.recv();
        if (resp == null) {
            throw new RuntimeException("Registration failed: timeout waiting for response");
        }
        if (resp[0] != HEARTBEAT_ACK) {
            throw new RuntimeException("Registration failed: unexpected response " + resp[0]);
        }

        registered = true;

        // Start heartbeat thread (every 10 seconds)
        heartbeatExecutor.scheduleAtFixedRate(
            this::sendHeartbeat, 10, 10, TimeUnit.SECONDS);
    }

    /**
     * Looks up an actor by name.
     *
     * @param name Actor name (can be "actor" or "manager::actor")
     * @return Lookup result with endpoint if found
     */
    public synchronized LookupResult lookupActor(String name) {
        LookupResult cached = cache.get(name);
        if (cached != null) {
            return cached;
        }

        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(LOOKUP_ACTOR);
        writeString(buf, name);
        writeString(buf, managerId != null ? managerId : "");

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        socket.send(new byte[0], ZMQ.SNDMORE);
        socket.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        // Receive response: empty delimiter frame, then data
        socket.recv(); // Empty delimiter
        byte[] resp = socket.recv();
        if (resp == null) {
            throw new RuntimeException("Lookup failed: timeout waiting for response");
        }
        ByteBuffer rb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
        if (rb.get() != LOOKUP_RESULT) {
            throw new RuntimeException("Unexpected response");
        }

        String actorId = readString(rb);
        boolean found = rb.get() != 0;
        boolean ambiguous = rb.get() != 0;
        String endpoint = readString(rb);
        String resultManagerId = readString(rb);

        LookupResult result = new LookupResult(actorId, found, ambiguous, endpoint, resultManagerId);
        if (found) {
            cache.put(name, result);
        }
        return result;
    }

    /**
     * Unregisters this manager from the GlobalRegistry.
     */
    public synchronized void unregister() {
        if (!registered || managerId == null) {
            return;
        }

        heartbeatExecutor.shutdown();

        ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(UNREGISTER_MANAGER);
        writeString(buf, managerId);

        // DEALER->ROUTER protocol: send empty delimiter frame, then data
        socket.send(new byte[0], ZMQ.SNDMORE);
        socket.send(Arrays.copyOf(buf.array(), buf.position()), 0);

        registered = false;
    }

    /**
     * Clears the lookup cache.
     */
    public void clearCache() {
        cache.clear();
    }

    /**
     * Returns true if this client is registered.
     */
    public boolean isRegistered() {
        return registered;
    }

    private void sendHeartbeat() {
        if (!registered || managerId == null) {
            return;
        }

        try {
            synchronized (this) {
                ByteBuffer buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
                buf.put(HEARTBEAT);
                writeString(buf, managerId);

                // DEALER->ROUTER protocol: send empty delimiter frame, then data
                socket.send(new byte[0], ZMQ.SNDMORE);
                socket.send(Arrays.copyOf(buf.array(), buf.position()), 0);

                // Receive response: empty delimiter frame, then data
                socket.recv(); // Empty delimiter
                socket.recv(); // HEARTBEAT_ACK
            }
        } catch (Exception e) {
            System.err.println("Heartbeat failed: " + e.getMessage());
        }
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

    @Override
    public void close() {
        unregister();
        try {
            heartbeatExecutor.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        socket.close();
    }

}

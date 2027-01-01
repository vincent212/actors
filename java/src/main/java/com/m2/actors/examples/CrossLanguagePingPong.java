package com.m2.actors.examples;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.local.Manager;
import com.m2.actors.remote.JsonSerializer;
import com.m2.actors.remote.MessageFactory;
import com.m2.actors.remote.RemoteActorRef;
import com.m2.actors.remote.ZmqReceiver;
import com.m2.actors.remote.ZmqSender;
import com.m2.actors.coordination.GroupManagerClient;
import com.m2.actors.registry.GlobalRegistryClient;
import com.m2.actors.registry.LookupResult;
import org.zeromq.ZContext;

import java.util.List;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cross-language ping-pong example.
 *
 * <p>This Java actor can communicate with C++, Python, or Rust actors
 * using ZeroMQ for transport and JSON for serialization.</p>
 *
 * <h3>Architecture:</h3>
 * <pre>
 * ┌──────────────────┐       ZMQ/JSON        ┌──────────────────┐
 * │   Java Process   │ ◄──────────────────►  │  C++/Python/Rust │
 * │                  │                       │     Process      │
 * │   JavaPinger     │                       │   RemotePonger   │
 * └──────────────────┘                       └──────────────────┘
 *         │                                          │
 *         └─────────────────┬────────────────────────┘
 *                           │
 *                   ┌───────┴───────┐
 *                   │ GlobalRegistry │
 *                   │  (optional)    │
 *                   └───────────────┘
 * </pre>
 *
 * <h3>Usage (with GlobalRegistry):</h3>
 * <pre>
 * # Terminal 1: Start GlobalRegistry
 * ./global_registry --port 5556
 *
 * # Terminal 2: Start C++ Ponger
 * ./cpp_ponger --registry tcp://localhost:5556
 *
 * # Terminal 3: Start Java Pinger
 * java -cp target/actors-1.0-SNAPSHOT.jar:target/dependency/* \
 *      com.m2.actors.examples.CrossLanguagePingPong \
 *      --registry tcp://localhost:5556 --target remote_pong
 * </pre>
 *
 * <h3>Usage (direct connection):</h3>
 * <pre>
 * # Terminal 1: Start C++ Ponger on port 6001
 * ./cpp_ponger --bind tcp://*:6001
 *
 * # Terminal 2: Start Java Pinger
 * java -cp target/actors-1.0-SNAPSHOT.jar:target/dependency/* \
 *      com.m2.actors.examples.CrossLanguagePingPong \
 *      --target-endpoint tcp://localhost:6001 --target remote_pong
 * </pre>
 */
public class CrossLanguagePingPong {

    // === Message Types (matching C++/Python/Rust) ===

    public static class PingMessage implements Message {
        private final int count;
        private final String sender;

        public PingMessage(int count, String sender) {
            this.count = count;
            this.sender = sender;
        }

        public int getCount() { return count; }
        public String getSender() { return sender; }
    }

    public static class PongMessage implements Message {
        private final int count;
        private final String responder;

        public PongMessage(int count, String responder) {
            this.count = count;
            this.responder = responder;
        }

        public int getCount() { return count; }
        public String getResponder() { return responder; }
    }

    // === Java Pinger Actor ===

    public static class JavaPinger extends Actor {
        private ActorRef remoteTarget;
        private final int maxPings;
        private int receivedPongs = 0;

        public JavaPinger(String name, int maxPings) {
            super(name);
            this.maxPings = maxPings;
        }

        public void setRemoteTarget(ActorRef target) {
            this.remoteTarget = target;
        }

        public void start() {
            System.out.println("[JavaPinger] Sending ping #1 to remote actor");
            send(remoteTarget, new PingMessage(1, getName()));
        }

        void on(PongMessage msg) {
            receivedPongs++;
            System.out.println("[JavaPinger] Received pong #" + msg.getCount() +
                " from " + msg.getResponder());

            if (receivedPongs < maxPings) {
                System.out.println("[JavaPinger] Sending ping #" + (receivedPongs + 1));
                send(remoteTarget, new PingMessage(receivedPongs + 1, getName()));
            } else {
                System.out.println("[JavaPinger] Completed " + maxPings + " cross-language ping-pongs!");
                getManager().stop();
            }
        }
    }

    // === Java Ponger Actor (for when Java is the responder) ===

    public static class JavaPonger extends Actor {
        public JavaPonger(String name) {
            super(name);
        }

        void on(PingMessage msg) {
            System.out.println("[JavaPonger] Received ping #" + msg.getCount() +
                " from " + msg.getSender());

            // Would need to look up sender's ActorRef to reply
            // For simplicity, this example only shows one-way ping
            System.out.println("[JavaPonger] (Replying requires sender ActorRef lookup)");
        }
    }

    // === Main ===

    public static void main(String[] args) {
        String registryEndpoint = null;
        String targetEndpoint = null;
        String targetActor = "remote_pong";
        String bindEndpoint = "tcp://*:6000";
        String managerId = "java_manager";
        int maxPings = 5;
        boolean isResponder = false;

        // Parse command line args
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--registry":
                    registryEndpoint = args[++i];
                    break;
                case "--target-endpoint":
                    targetEndpoint = args[++i];
                    break;
                case "--target":
                    targetActor = args[++i];
                    break;
                case "--bind":
                    bindEndpoint = args[++i];
                    break;
                case "--manager":
                    managerId = args[++i];
                    break;
                case "--pings":
                    maxPings = Integer.parseInt(args[++i]);
                    break;
                case "--responder":
                    isResponder = true;
                    break;
                case "--help":
                    printUsage();
                    return;
            }
        }

        System.out.println("=== Cross-Language Java Actor Example ===\n");

        try (ZContext context = new ZContext()) {
            // Set up message factory
            MessageFactory factory = new MessageFactory();
            factory.register("PingMessage", PingMessage.class);
            factory.register("PongMessage", PongMessage.class);

            JsonSerializer serializer = new JsonSerializer(factory);
            ZmqSender sender = new ZmqSender(context);

            // Determine bind port from endpoint
            String bindPort = bindEndpoint.replaceAll(".*:(\\d+)$", "$1");
            String myEndpoint = "tcp://localhost:" + bindPort;

            Manager manager = new Manager(myEndpoint, managerId);

            // Set up receiver for incoming messages
            ZmqReceiver receiver = new ZmqReceiver(context, bindEndpoint, manager, serializer);
            ExecutorService receiverThread = Executors.newSingleThreadExecutor();
            receiverThread.submit(receiver);

            if (isResponder) {
                // Act as ponger (responder)
                System.out.println("[Setup] Running as responder on " + bindEndpoint);

                JavaPonger ponger = new JavaPonger("java_pong");
                manager.spawn(ponger);

                // Register with GlobalRegistry if specified
                if (registryEndpoint != null) {
                    try (GlobalRegistryClient registry = new GlobalRegistryClient(context, registryEndpoint)) {
                        registry.registerManager(managerId, myEndpoint, List.of("java_pong"));
                        System.out.println("[Setup] Registered with GlobalRegistry at " + registryEndpoint);

                        // Run until interrupted
                        System.out.println("[Setup] Waiting for pings... (Ctrl+C to stop)");
                        manager.awaitTermination();
                    }
                } else {
                    System.out.println("[Setup] Waiting for pings... (Ctrl+C to stop)");
                    manager.awaitTermination();
                }
            } else {
                // Act as pinger (initiator)
                JavaPinger pinger = new JavaPinger("java_ping", maxPings);
                manager.spawn(pinger);

                // Find or create remote actor reference
                ActorRef remoteRef;

                if (registryEndpoint != null) {
                    // Look up via GlobalRegistry
                    try (GlobalRegistryClient registry = new GlobalRegistryClient(context, registryEndpoint)) {
                        registry.registerManager(managerId, myEndpoint, List.of("java_ping"));
                        System.out.println("[Setup] Registered with GlobalRegistry at " + registryEndpoint);

                        LookupResult result = registry.lookupActor(targetActor);
                        if (!result.isSuccess()) {
                            System.err.println("Failed to find actor: " + targetActor);
                            if (result.ambiguous()) {
                                System.err.println("Actor name is ambiguous - use qualified name (manager::actor)");
                            }
                            return;
                        }

                        System.out.println("[Setup] Found " + targetActor + " at " + result.endpoint());
                        remoteRef = new RemoteActorRef(targetActor, result.endpoint(), sender, serializer);
                    }
                } else if (targetEndpoint != null) {
                    // Direct connection
                    System.out.println("[Setup] Connecting directly to " + targetEndpoint);
                    remoteRef = new RemoteActorRef(targetActor, targetEndpoint, sender, serializer);
                } else {
                    System.err.println("Must specify --registry or --target-endpoint");
                    printUsage();
                    return;
                }

                pinger.setRemoteTarget(remoteRef);
                pinger.start();

                // Run event loop
                manager.awaitTermination();
            }

            // Cleanup
            receiver.stop();
            receiverThread.shutdown();
            sender.close();

        } catch (Exception e) {
            e.printStackTrace();
        }

        System.out.println("\nDone!");
    }

    private static void printUsage() {
        System.out.println("Usage: CrossLanguagePingPong [options]");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  --registry <endpoint>       GlobalRegistry endpoint (e.g., tcp://localhost:5556)");
        System.out.println("  --target-endpoint <endpoint> Direct endpoint for remote actor");
        System.out.println("  --target <name>             Remote actor name (default: remote_pong)");
        System.out.println("  --bind <endpoint>           Endpoint to bind for receiving (default: tcp://*:6000)");
        System.out.println("  --manager <id>              Manager ID (default: java_manager)");
        System.out.println("  --pings <n>                 Number of ping-pongs (default: 5)");
        System.out.println("  --responder                 Run as responder instead of initiator");
        System.out.println("  --help                      Show this help");
    }
}

package com.m2.actors.console;

import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

import java.lang.management.ManagementFactory;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * MQ0ServerActor - ZMQ REP server for monitoring
 *
 * Matches Python MQ0ServerActor and C++ frame::cons::MQ0ServerActor
 *
 * Provides ZMQ REP socket interface for querying actors.
 *
 * Built-in commands (handled directly):
 * - pid  : Return process ID
 * - time : Return current time
 * - quit : Shutdown the system
 *
 * All other commands forwarded to ConsoleActor.
 *
 * Example usage:
 *   ActorRef consoleRef = manager.spawn(new ConsoleActor("Console", manager));
 *   MQ0ServerActor mq0 = new MQ0ServerActor("MQ0Server", consoleRef, 9002);
 *   manager.spawn(mq0);
 *
 *   // From external client:
 *   // zmq_client.send("get actors") -> Returns JSON
 */
public class MQ0ServerActor extends Actor {

    private final ActorRef consoleRef;
    private final int port;

    private ZContext context;
    private ZMQ.Socket socket;
    private volatile boolean running = false;

    /**
     * Create MQ0 server actor.
     *
     * @param name       Actor name (typically "MQ0Server")
     * @param consoleRef Reference to ConsoleActor for query forwarding
     * @param port       ZMQ REP port (default 9002)
     */
    public MQ0ServerActor(String name, ActorRef consoleRef, int port) {
        super(name);
        this.consoleRef = consoleRef;
        this.port = port;
    }

    /**
     * Internal message for polling cycle.
     */
    static class PollTimeout implements Message {
    }

    @Override
    protected void onStart() {
        System.out.println("MQ0ServerActor: Initializing on port " + port);

        // Create ZMQ context and socket
        context = new ZContext();
        socket = context.createSocket(SocketType.REP);

        // Set socket options
        socket.setReceiveTimeOut(100);  // 100ms receive timeout (non-blocking)
        socket.setSendTimeOut(10000);   // 10s send timeout
        socket.setLinger(0);            // Don't wait on close

        // Bind to port
        String bindAddr = "tcp://*:" + port;
        socket.bind(bindAddr);

        running = true;
        System.out.println("MQ0_server started on " + bindAddr);

        // Start polling loop
        scheduleContinue();
    }

    @Override
    protected void onStop() {
        System.out.println("MQ0ServerActor: Shutting down");
        running = false;

        if (socket != null) {
            socket.close();
            socket = null;
        }

        if (context != null) {
            context.close();
            context = null;
        }

        System.out.println("MQ0_server shutdown complete");
    }

    /**
     * Handle PollTimeout message - check for incoming ZMQ requests.
     */
    void on(PollTimeout msg) {
        if (!running || socket == null) {
            return;
        }

        try {
            // Non-blocking receive
            byte[] request = socket.recv(ZMQ.DONTWAIT);

            if (request != null) {
                String command = new String(request, "UTF-8");
                handleCommand(command);
            }
        } catch (Exception e) {
            // Ignore timeout errors (EAGAIN)
            if (!e.getMessage().contains("EAGAIN")) {
                System.err.println("MQ0_server error receiving: " + e.getMessage());
            }
        }

        // Schedule next poll
        scheduleContinue();
    }

    /**
     * Handle incoming command from ZMQ client.
     * Built-in commands processed directly, others forwarded to Console.
     */
    private void handleCommand(String command) {
        // Trim whitespace
        String cmd = command.trim();

        String response;

        // Built-in commands
        if (cmd.equals("pid")) {
            response = getPid();
        } else if (cmd.equals("time")) {
            response = getTime();
        } else if (cmd.equals("quit")) {
            response = "Shutting down...";
            running = false;
            // Note: In full implementation, this would trigger Manager shutdown
        } else {
            // Forward to Console using fastSend for synchronous response
            response = forwardToConsole(cmd);
        }

        // Send response
        try {
            socket.send(response.getBytes("UTF-8"), 0);
        } catch (Exception e) {
            System.err.println("MQ0_server error sending response: " + e.getMessage());
        }
    }

    /**
     * Forward command to ConsoleActor and return response.
     */
    private String forwardToConsole(String cmd) {
        try {
            Cmd cmdMsg = new Cmd(cmd);
            Optional<Message> replyMsg = fastSend(consoleRef, cmdMsg);

            if (replyMsg.isPresent()) {
                Message reply = replyMsg.get();
                if (reply instanceof CmdR) {
                    return ((CmdR) reply).getRes();
                } else {
                    return "ERROR: Unexpected response type";
                }
            } else {
                return "ERROR: No response from Console";
            }
        } catch (Exception e) {
            return "ERROR: " + e.getMessage();
        }
    }

    /**
     * Get process ID.
     */
    private String getPid() {
        String jvmName = ManagementFactory.getRuntimeMXBean().getName();
        // JVM name format: "pid@hostname"
        String pid = jvmName.split("@")[0];
        return pid;
    }

    /**
     * Get current UTC time.
     */
    private String getTime() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'");
        return ZonedDateTime.now(java.time.ZoneOffset.UTC).format(formatter);
    }

    /**
     * Schedule next polling cycle by sending self-message.
     */
    private void scheduleContinue() {
        if (running) {
            // Send self-message to continue polling
            try {
                ActorRef selfRef = getManager().getActorRef(getName());
                if (selfRef != null) {
                    send(selfRef, new PollTimeout());
                }
            } catch (Exception e) {
                // Ignore errors during shutdown
            }
        }
    }
}

package com.m2.actors.console;

import com.m2.actors.core.Actor;
import com.m2.actors.local.Manager;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * ConsoleActor - Central monitoring hub for actor introspection
 *
 * Matches Python ConsoleActor and C++ frame::cons::ConsoleActor
 *
 * Provides built-in queries:
 * - "actors"  - List all managed actors with queue sizes
 * - "qlen"    - Show non-empty queue lengths
 * - "msg"     - Show message counts (placeholder for future stats)
 * - "help"    - Show available commands
 *
 * Custom actors can implement their own Get handlers to respond to queries.
 *
 * Example usage:
 *   ConsoleActor console = new ConsoleActor("Console", manager);
 *   ActorRef consoleRef = manager.spawn(console);
 *
 *   // Query from another actor
 *   Get query = new Get("actors");
 *   Optional<Message> response = fastSend(consoleRef, query);
 *   Page page = (Page) response.get();
 *   System.out.println(page.getVal());  // JSON-formatted table
 */
public class ConsoleActor extends Actor {

    private final Manager manager;

    /**
     * Create a ConsoleActor.
     *
     * @param name    Actor name (typically "Console")
     * @param manager The Manager to introspect
     */
    public ConsoleActor(String name, Manager manager) {
        super(name);
        this.manager = manager;
    }

    /**
     * Handle Get query messages.
     * Dispatches to appropriate query handler based on 'what' field.
     */
    void on(Get msg) {
        String response = handleGetSync(msg);
        reply(new Page(response));
    }

    /**
     * Handle Cmd command messages.
     * Parses command buffer and converts to Get query.
     */
    void on(Cmd msg) {
        String cmdBuf = msg.getBuf().trim();

        if (cmdBuf.isEmpty()) {
            reply(new CmdR("ERROR: Empty command"));
            return;
        }

        // Parse as Get message
        Get getMsg = parseCommand(cmdBuf);
        String response = handleGetSync(getMsg);

        reply(new CmdR(response));
    }

    /**
     * Synchronous Get handler.
     * Dispatches to built-in queries or returns error.
     */
    private String handleGetSync(Get msg) {
        String what = msg.getWhat();

        switch (what) {
            case "actors":
                return getActors();
            case "qlen":
                return getQueueLengths();
            case "msg":
                return getMessageCounts();
            case "help":
                return getHelp();
            default:
                return "ERROR: Unknown query '" + what + "'\nTry 'help' for available commands";
        }
    }

    /**
     * Returns list of all managed actors with queue sizes.
     */
    private String getActors() {
        Table table = new Table("Actors", Arrays.asList("Name", "Type", "Queue Size"));

        // Iterate through all actors in the manager
        for (int i = 0; i < manager.actorCount(); i++) {
            // Get actor names via iteration (Manager doesn't expose actors map directly)
            // We'll need to add a helper method or access the map differently
        }

        // For now, we'll use reflection to access the actors map
        try {
            java.lang.reflect.Field actorsField = Manager.class.getDeclaredField("actors");
            actorsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Actor> actors = (Map<String, Actor>) actorsField.get(manager);

            for (Map.Entry<String, Actor> entry : actors.entrySet()) {
                String name = entry.getKey();
                Actor actor = entry.getValue();
                table.addRow();
                table.setValue(name);
                table.setValue(actor.getClass().getSimpleName());
                table.setValue(actor.pendingMessages());
            }
        } catch (Exception e) {
            return "ERROR: Could not access actor list: " + e.getMessage();
        }

        return table.toJson(true);
    }

    /**
     * Returns non-empty queue lengths.
     */
    private String getQueueLengths() {
        Table table = new Table("Queue Lengths", Arrays.asList("Actor", "Queue Size"));

        try {
            java.lang.reflect.Field actorsField = Manager.class.getDeclaredField("actors");
            actorsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Actor> actors = (Map<String, Actor>) actorsField.get(manager);

            for (Map.Entry<String, Actor> entry : actors.entrySet()) {
                String name = entry.getKey();
                Actor actor = entry.getValue();
                int qlen = actor.pendingMessages();
                if (qlen > 0) {  // Only show non-empty queues
                    table.addRow();
                    table.setValue(name);
                    table.setValue(qlen);
                }
            }
        } catch (Exception e) {
            return "ERROR: Could not access queue lengths: " + e.getMessage();
        }

        return table.toJson(true);
    }

    /**
     * Returns message counts by actor.
     * Note: Java actors don't currently track per-type message counts,
     * so this returns pending message counts instead.
     */
    private String getMessageCounts() {
        Table table = new Table("Message Counts", Arrays.asList("Actor", "Pending Messages"));

        try {
            java.lang.reflect.Field actorsField = Manager.class.getDeclaredField("actors");
            actorsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Actor> actors = (Map<String, Actor>) actorsField.get(manager);

            for (Map.Entry<String, Actor> entry : actors.entrySet()) {
                String name = entry.getKey();
                Actor actor = entry.getValue();
                int count = actor.pendingMessages();
                table.addRow();
                table.setValue(name);
                table.setValue(count);
            }
        } catch (Exception e) {
            return "ERROR: Could not access message counts: " + e.getMessage();
        }

        return table.toJson(true);
    }

    /**
     * Returns help text.
     */
    private String getHelp() {
        return "Java Actor Framework Console\n" +
               "==============================\n" +
               "\n" +
               "Built-in Commands:\n" +
               "  actors      - List all managed actors\n" +
               "  qlen        - Show queue lengths for actors\n" +
               "  msg         - Show message counts by actor\n" +
               "  help        - Show this help message\n" +
               "\n" +
               "Custom Queries (via Get message):\n" +
               "  Send Get(what, kv) to query specific actors.\n" +
               "  Actors respond with Page(table.toJson())\n" +
               "\n" +
               "Example MQ0 Commands:\n" +
               "  get actors\n" +
               "  get qlen\n" +
               "  get msg\n" +
               "  get status         (forwarded to actor if implemented)\n" +
               "  get positions      (forwarded to actor if implemented)\n";
    }

    /**
     * Parse command buffer into Get message.
     * Supports:
     * - Direct commands: "actors", "qlen", "msg", "help"
     * - Get format: "get <what> [key=value ...]"
     */
    private Get parseCommand(String cmdBuf) {
        String[] parts = cmdBuf.split("\\s+");
        if (parts.length == 0) {
            return new Get("help");
        }

        String cmd = parts[0].toLowerCase();

        // Direct commands
        if (cmd.equals("actors") || cmd.equals("qlen") || cmd.equals("msg") || cmd.equals("help")) {
            return new Get(cmd);
        }

        // "get <what> [key=value ...]" format
        if (cmd.equals("get")) {
            if (parts.length < 2) {
                return new Get("help");  // Default to help
            }

            String what = parts[1];

            // Parse key=value pairs
            Map<String, String> kv = new HashMap<>();
            for (int i = 2; i < parts.length; i++) {
                String param = parts[i];
                int eqPos = param.indexOf('=');
                if (eqPos != -1) {
                    String key = param.substring(0, eqPos);
                    String val = param.substring(eqPos + 1);
                    kv.put(key, val);
                }
            }

            return new Get(what, kv);
        }

        // Unknown command
        return new Get("help");
    }
}

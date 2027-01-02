package com.m2.actors.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.m2.actors.core.Actor;
import com.m2.actors.core.ActorRef;
import com.m2.actors.core.Message;
import com.m2.actors.local.Manager;
import org.junit.jupiter.api.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive tests for Java monitoring infrastructure.
 * Matches C++ test_monitoring.cpp structure (22 tests).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MonitoringTest {

    // ========== Table Tests (7 tests) ==========

    @Test
    @Order(1)
    void testEmptyTableJSON() {
        Table table = new Table("Empty", java.util.Arrays.asList("Col1", "Col2"));
        String json = table.toJson(true);

        // Parse and verify JSON structure
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("Empty", obj.get("title").getAsString());

        JsonArray columns = obj.getAsJsonArray("columns");
        assertEquals(2, columns.size());
        assertEquals("Col1", columns.get(0).getAsString());
        assertEquals("Col2", columns.get(1).getAsString());

        JsonArray rows = obj.getAsJsonArray("rows");
        assertEquals(0, rows.size());
    }

    @Test
    @Order(2)
    void testSingleRowJSON() {
        Table table = new Table("Test", java.util.Arrays.asList("Name", "Value"));
        table.addRow();
        table.setValue("Alice");
        table.setValue(42);

        String json = table.toJson(true);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();

        assertEquals("Test", obj.get("title").getAsString());

        JsonArray rows = obj.getAsJsonArray("rows");
        assertEquals(1, rows.size());

        JsonArray row0 = rows.get(0).getAsJsonArray();
        assertEquals("Alice", row0.get(0).getAsString());
        assertEquals(42, row0.get(1).getAsInt());
    }

    @Test
    @Order(3)
    void testMultipleRowsJSON() {
        Table table = new Table("Actors", java.util.Arrays.asList("ID", "Status"));

        table.addRow();
        table.setValue(1);
        table.setValue("running");

        table.addRow();
        table.setValue(2);
        table.setValue("stopped");

        String json = table.toJson(true);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();

        JsonArray rows = obj.getAsJsonArray("rows");
        assertEquals(2, rows.size());
    }

    @Test
    @Order(4)
    void testMixedTypesJSON() {
        Table table = new Table("Mixed", java.util.Arrays.asList("Str", "Int", "Double", "Bool"));
        table.addRow();
        table.setValue("test");
        table.setValue(123);
        table.setValue(45.67);
        table.setValue(true);

        String json = table.toJson(true);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();

        JsonArray row0 = obj.getAsJsonArray("rows").get(0).getAsJsonArray();
        assertEquals("test", row0.get(0).getAsString());
        assertEquals(123, row0.get(1).getAsInt());
        assertEquals(45.67, row0.get(2).getAsDouble(), 0.01);
        assertEquals(true, row0.get(3).getAsBoolean());
    }

    @Test
    @Order(5)
    void testLegacyTabDelimitedFormat() {
        Table table = new Table("Test", java.util.Arrays.asList("A", "B", "C"));
        table.addRow();
        table.setValue("x");
        table.setValue("y");
        table.setValue("z");

        String output = table.toString();

        // Verify tab-delimited format
        String[] lines = output.split("\n");
        assertTrue(lines.length >= 2); // Header + at least one row

        // Check header (title\tA\tB\tC)
        assertTrue(lines[0].contains("Test"));
        assertTrue(lines[0].contains("A"));

        // Check row
        assertTrue(lines[1].contains("x"));
        assertTrue(lines[1].contains("y"));
        assertTrue(lines[1].contains("z"));
    }

    @Test
    @Order(6)
    void testCompactJSON() {
        Table table = new Table("Compact", java.util.Arrays.asList("X"));
        table.addRow();
        table.setValue(1);

        String compact = table.toJson(false);
        String pretty = table.toJson(true);

        // Compact should have no newlines (or very few)
        assertTrue(compact.length() < pretty.length());
        assertFalse(compact.contains("\n  ")); // No indentation
    }

    @Test
    @Order(7)
    void testLargeTable() {
        Table table = new Table("Large", java.util.Arrays.asList("ID", "Value"));

        for (int i = 0; i < 100; i++) {
            table.addRow();
            table.setValue(i);
            table.setValue("value_" + i);
        }

        String json = table.toJson(true);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        JsonArray rows = obj.getAsJsonArray("rows");

        assertEquals(100, rows.size());
    }

    // ========== Message Tests (6 tests) ==========

    @Test
    @Order(8)
    void testGetMessageBasic() {
        Get msg = new Get("actors");
        assertEquals("actors", msg.getWhat());
        assertTrue(msg.getKv().isEmpty());
    }

    @Test
    @Order(9)
    void testGetMessageWithKV() {
        Map<String, String> kv = new HashMap<>();
        kv.put("owner", "SIMULATOR");
        kv.put("date", "2024-01-01");

        Get msg = new Get("pnl", kv);
        assertEquals("pnl", msg.getWhat());
        assertEquals(2, msg.getKv().size());
        assertEquals("SIMULATOR", msg.getKv().get("owner"));
        assertEquals("2024-01-01", msg.getKv().get("date"));
    }

    @Test
    @Order(10)
    void testPageMessage() {
        String jsonData = "{\"title\":\"Test\",\"rows\":[]}";
        Page msg = new Page(jsonData);
        assertEquals(jsonData, msg.getVal());
    }

    @Test
    @Order(11)
    void testCmdMessage() {
        Cmd msg = new Cmd("get actors");
        assertEquals("get actors", msg.getBuf());
    }

    @Test
    @Order(12)
    void testCmdRMessage() {
        CmdR msg = new CmdR("{\"result\":\"ok\"}");
        assertEquals("{\"result\":\"ok\"}", msg.getRes());
    }

    @Test
    @Order(13)
    void testMessageChain() {
        // Simulate request-response cycle
        Get query = new Get("status");

        // Actor would process and return Page
        Table result = new Table("Status", java.util.Arrays.asList("Key", "Value"));
        result.addRow();
        result.setValue("state");
        result.setValue("running");

        Page response = new Page(result.toJson(true));

        assertNotNull(response.getVal());
        assertTrue(response.getVal().contains("Status"));
        assertTrue(response.getVal().contains("running"));
    }

    // ========== ConsoleActor Tests (3 tests) ==========

    @Test
    @Order(14)
    void testGetActorsQuery() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        // Create some test actors
        DummyActor actor1 = new DummyActor("Actor1");
        DummyActor actor2 = new DummyActor("Actor2");

        manager.spawn(actor1);
        manager.spawn(actor2);

        // Create Console
        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        // Create sender actor (cannot fastSend to self)
        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        // Query actors list
        Get query = new Get("actors");
        Optional<Message> response = sender.fastSend(consoleRef, query);

        assertTrue(response.isPresent());
        assertTrue(response.get() instanceof Page);

        String json = ((Page) response.get()).getVal();
        assertNotNull(json);

        // Verify JSON structure
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("Actors", obj.get("title").getAsString());

        JsonArray rows = obj.getAsJsonArray("rows");
        assertTrue(rows.size() >= 2); // At least Actor1, Actor2

        // Cleanup
        manager.stopAllActors();
    }

    @Test
    @Order(15)
    void testGetQueueLengthsQuery() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        DummyActor actor = new DummyActor("TestActor");
        ActorRef actorRef = manager.spawn(actor);

        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        // Create sender actor
        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        // Send messages to create queue
        for (int i = 0; i < 5; i++) {
            actor.send(actorRef, new DummyMessage());
        }

        // Small delay to ensure messages are queued
        Thread.sleep(50);

        // Query queue lengths
        Get query = new Get("qlen");
        Optional<Message> response = sender.fastSend(consoleRef, query);

        assertTrue(response.isPresent());
        String json = ((Page) response.get()).getVal();

        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("Queue Lengths", obj.get("title").getAsString());

        // Cleanup
        manager.stopAllActors();
    }

    @Test
    @Order(16)
    void testHelpQuery() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        // Create sender actor
        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        Get query = new Get("help");
        Optional<Message> response = sender.fastSend(consoleRef, query);

        assertTrue(response.isPresent());
        String help = ((Page) response.get()).getVal();

        assertNotNull(help);
        assertTrue(help.contains("Console"));
        assertTrue(help.contains("actors"));
        assertTrue(help.contains("qlen"));
        assertTrue(help.contains("help"));

        // Cleanup
        console.stop();
    }

    // ========== Command Parsing Tests (4 tests) ==========

    @Test
    @Order(17)
    void testParseDirectCommand() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        Cmd cmd = new Cmd("actors");
        Optional<Message> response = sender.fastSend(consoleRef, cmd);

        assertTrue(response.isPresent());
        assertTrue(response.get() instanceof CmdR);

        String result = ((CmdR) response.get()).getRes();
        assertTrue(result.contains("Actors"));

        // Cleanup
        console.stop();
    }

    @Test
    @Order(18)
    void testParseGetCommand() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        Cmd cmd = new Cmd("get help");
        Optional<Message> response = sender.fastSend(consoleRef, cmd);

        assertTrue(response.isPresent());
        String result = ((CmdR) response.get()).getRes();
        assertTrue(result.contains("Console"));

        // Cleanup
        console.stop();
    }

    @Test
    @Order(19)
    void testParseGetWithParams() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        // Command with key=value parameters
        Cmd cmd = new Cmd("get status owner=SIMULATOR date=2024-01-01");
        Optional<Message> response = sender.fastSend(consoleRef, cmd);

        assertTrue(response.isPresent());
        // Will return error since 'status' is not a built-in command
        String result = ((CmdR) response.get()).getRes();
        assertTrue(result.contains("ERROR") || result.contains("Unknown"));

        // Cleanup
        console.stop();
    }

    @Test
    @Order(20)
    void testParseEmptyCommand() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");
        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        Cmd cmd = new Cmd("   ");
        Optional<Message> response = sender.fastSend(consoleRef, cmd);

        assertTrue(response.isPresent());
        String result = ((CmdR) response.get()).getRes();
        assertTrue(result.contains("ERROR"));

        // Cleanup
        console.stop();
    }

    // ========== Get Handler Pattern Tests (2 tests) ==========

    @Test
    @Order(21)
    void testCustomActorGetHandler() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        CustomActor custom = new CustomActor("Custom");
        ActorRef customRef = manager.spawn(custom);

        // Create sender actor
        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        // Query custom actor
        Get query = new Get("status");
        Optional<Message> response = sender.fastSend(customRef, query);

        assertTrue(response.isPresent());
        assertTrue(response.get() instanceof Page);

        String json = ((Page) response.get()).getVal();
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("Custom Status", obj.get("title").getAsString());

        // Cleanup
        custom.stop();
    }

    @Test
    @Order(22)
    void testConsoleIntegrationWithCustomActor() throws Exception {
        Manager manager = new Manager("tcp://localhost:5555");

        CustomActor custom = new CustomActor("Custom");
        manager.spawn(custom);

        ConsoleActor console = new ConsoleActor("Console", manager);
        ActorRef consoleRef = manager.spawn(console);

        // Create sender actor
        DummyActor sender = new DummyActor("Sender");
        manager.spawn(sender);

        // Query actors list should include Custom
        Get query = new Get("actors");
        Optional<Message> response = sender.fastSend(consoleRef, query);

        assertTrue(response.isPresent());
        String json = ((Page) response.get()).getVal();

        assertTrue(json.contains("Custom"));
        assertTrue(json.contains("Console"));

        // Cleanup
        manager.stopAllActors();
    }

    // ========== Helper Classes ==========

    /**
     * Simple dummy actor for testing.
     */
    static class DummyActor extends Actor {
        public DummyActor(String name) {
            super(name);
        }

        void on(DummyMessage msg) {
            // Do nothing
        }
    }

    /**
     * Dummy message for testing.
     */
    static class DummyMessage implements Message {
    }

    /**
     * Custom actor that implements Get handler.
     */
    static class CustomActor extends Actor {
        public CustomActor(String name) {
            super(name);
        }

        void on(Get msg) {
            if (msg.getWhat().equals("status")) {
                Table table = new Table("Custom Status", java.util.Arrays.asList("Key", "Value"));
                table.addRow();
                table.setValue("state");
                table.setValue("running");

                reply(new Page(table.toJson(true)));
            } else {
                reply(new Page("ERROR: Unknown query"));
            }
        }
    }
}

package com.m2.actors.coordination;

import org.junit.jupiter.api.*;
import org.zeromq.ZContext;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for GroupManagerClient.
 * These tests require the C++ GroupManager (coordinator) server to be built.
 *
 * Run with: mvn test -Dtest=GroupManagerClientIntegrationTest
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GroupManagerClientIntegrationTest {

    private static final int PORT = 16558;
    private static final String ADDRESS = "tcp://localhost:" + PORT;
    private static final String BIND_ADDRESS = "tcp://*:" + PORT;

    private static Process coordinatorProcess;
    private static ZContext context;

    @BeforeAll
    static void startCoordinator() throws Exception {
        // Find and start the GroupManager
        String coordinatorBin = findCoordinatorBinary();
        if (coordinatorBin == null) {
            throw new RuntimeException(
                "GroupManager binary not found. Build it with: cd actors/cpp && make coordinator");
        }

        ProcessBuilder pb = new ProcessBuilder(
            coordinatorBin,
            "--address", BIND_ADDRESS
        );
        pb.inheritIO();
        coordinatorProcess = pb.start();

        // Wait for coordinator to start
        Thread.sleep(500);

        if (!coordinatorProcess.isAlive()) {
            throw new RuntimeException("GroupManager failed to start");
        }

        context = new ZContext();
    }

    @AfterAll
    static void stopCoordinator() {
        if (context != null) {
            context.close();
        }
        if (coordinatorProcess != null) {
            coordinatorProcess.destroy();
            try {
                coordinatorProcess.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                coordinatorProcess.destroyForcibly();
            }
        }
    }

    private static String findCoordinatorBinary() {
        String[] paths = {
            "../cpp/group_manager",
            "../../actors/cpp/group_manager",
            "/home/vm/m2_kaspr/actors/cpp/group_manager",
            "../cpp/coordinator",
            "../../actors/cpp/coordinator",
            "/home/vm/m2_kaspr/actors/cpp/coordinator"
        };

        for (String path : paths) {
            java.io.File f = new java.io.File(path);
            if (f.exists() && f.canExecute()) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    @Test
    @Order(1)
    void testRegisterGroup() throws Exception {
        try (GroupManagerClient client = new GroupManagerClient(context, ADDRESS, "test_group_1")) {
            // Should not throw
            client.registerGroup();
        }
    }

    @Test
    @Order(2)
    void testRegisterActor() throws Exception {
        try (GroupManagerClient client = new GroupManagerClient(context, ADDRESS, "test_group_2")) {
            client.registerGroup();

            // Should not throw
            client.registerActor("actor1");
            client.registerActor("actor2");
        }
    }

    @Test
    @Order(3)
    void testPermissionRequestGrant() throws Exception {
        try (GroupManagerClient client = new GroupManagerClient(context, ADDRESS, "perm_test_group")) {
            client.registerGroup();
            client.registerActor("worker");

            // Send a permission token (simulating a message being sent to worker)
            // Full actor ID format is "group.actor"
            String fullActorId = "perm_test_group.worker";
            client.sendPermissionToken(fullActorId, "perm_test_group.sender", System.nanoTime());

            // Request permission - must use full actor ID
            long seq = client.requestPermission(fullActorId);

            // Should get granted since worker is at head of queue
            assertTrue(seq >= 0, "Permission should be granted with sequence >= 0");

            // Signal done - must use full actor ID
            client.permissionDone(fullActorId, seq);
        }
    }

    @Test
    @Order(4)
    void testPermissionSequenceIncrements() throws Exception {
        try (GroupManagerClient client = new GroupManagerClient(context, ADDRESS, "seq_test_group")) {
            client.registerGroup();
            client.registerActor("seqactor");

            // Full actor ID format is "group.actor"
            String fullActorId = "seq_test_group.seqactor";

            // First permission cycle
            client.sendPermissionToken(fullActorId, "sender", System.nanoTime());
            long seq1 = client.requestPermission(fullActorId);
            assertTrue(seq1 >= 0);
            client.permissionDone(fullActorId, seq1);

            // Second permission cycle
            client.sendPermissionToken(fullActorId, "sender", System.nanoTime());
            long seq2 = client.requestPermission(fullActorId);
            assertTrue(seq2 >= 0);
            assertTrue(seq2 > seq1, "Sequence should increment");
            client.permissionDone(fullActorId, seq2);
        }
    }

    @Test
    @Order(5)
    @Disabled("Requires multi-group coordination setup")
    void testMultiGroupCoordination() throws Exception {
        // This would test coordination between multiple groups
        // but requires more complex setup
    }

    @Test
    @Order(6)
    void testPermissionTokenWithMessageType() throws Exception {
        try (GroupManagerClient client = new GroupManagerClient(context, ADDRESS, "msgtype_test_group")) {
            // Register group and actor
            client.registerGroup();
            client.registerActor("receiver");

            String fullActorId = "msgtype_test_group.receiver";

            // Send permission token with message type
            client.sendPermissionToken(fullActorId, "msgtype_test_group.sender", System.nanoTime(), "NewOrder");

            // Request permission
            long seq = client.requestPermission(fullActorId);
            assertTrue(seq >= 0, "Permission should be granted");

            // Signal done
            client.permissionDone(fullActorId, seq);
        }
    }
}

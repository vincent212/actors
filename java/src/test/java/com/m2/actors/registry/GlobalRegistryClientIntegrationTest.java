package com.m2.actors.registry;

import org.junit.jupiter.api.*;
import org.zeromq.ZContext;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for GlobalRegistryClient.
 * These tests require the C++ GlobalRegistry server to be built.
 *
 * Run with: mvn test -Dtest=GlobalRegistryClientIntegrationTest
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GlobalRegistryClientIntegrationTest {

    private static final int PORT = 16557;
    private static final String ADDRESS = "tcp://localhost:" + PORT;
    private static final String BIND_ADDRESS = "tcp://*:" + PORT;

    private static Process registryProcess;
    private static ZContext context;

    @BeforeAll
    static void startRegistry() throws Exception {
        // Find and start the GlobalRegistry
        String registryBin = findRegistryBinary();
        if (registryBin == null) {
            throw new RuntimeException(
                "GlobalRegistry binary not found. Build it with: cd actors/cpp && make registry");
        }

        ProcessBuilder pb = new ProcessBuilder(
            registryBin,
            "--address", BIND_ADDRESS,
            "--heartbeat-timeout", "5"
        );
        pb.inheritIO();
        registryProcess = pb.start();

        // Wait for registry to start
        Thread.sleep(500);

        if (!registryProcess.isAlive()) {
            throw new RuntimeException("GlobalRegistry failed to start");
        }

        context = new ZContext();
    }

    @AfterAll
    static void stopRegistry() {
        if (context != null) {
            context.close();
        }
        if (registryProcess != null) {
            registryProcess.destroy();
            try {
                registryProcess.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                registryProcess.destroyForcibly();
            }
        }
    }

    private static String findRegistryBinary() {
        String[] paths = {
            "../cpp/global_registry",
            "../../actors/cpp/global_registry",
            "/home/vm/m2_kaspr/actors/cpp/global_registry"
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
    void testRegisterManager() throws Exception {
        try (GlobalRegistryClient client = new GlobalRegistryClient(context, ADDRESS)) {
            // Should not throw
            client.registerManager(
                "test_manager_1",
                "tcp://localhost:7001",
                List.of("actor1", "actor2")
            );
        }
    }

    @Test
    @Order(2)
    void testLookupActorFound() throws Exception {
        // First register a manager
        try (GlobalRegistryClient client = new GlobalRegistryClient(context, ADDRESS)) {
            client.registerManager(
                "lookup_test_manager",
                "tcp://localhost:7002",
                List.of("findme", "another")
            );

            // Lookup should find the actor
            LookupResult result = client.lookupActor("findme");

            assertTrue(result.found(), "Actor should be found");
            assertFalse(result.ambiguous(), "Actor should not be ambiguous");
            assertEquals("tcp://localhost:7002", result.endpoint());
            assertEquals("lookup_test_manager", result.managerId());
        }
    }

    @Test
    @Order(3)
    void testLookupActorNotFound() throws Exception {
        try (GlobalRegistryClient client = new GlobalRegistryClient(context, ADDRESS)) {
            client.registerManager(
                "notfound_test",
                "tcp://localhost:7003",
                List.of("exists")
            );

            LookupResult result = client.lookupActor("nonexistent_actor");

            assertFalse(result.found(), "Actor should not be found");
            assertFalse(result.ambiguous(), "Should not be ambiguous");
        }
    }

    @Test
    @Order(4)
    void testQualifiedLookup() throws Exception {
        try (GlobalRegistryClient client = new GlobalRegistryClient(context, ADDRESS)) {
            client.registerManager(
                "qualified_mgr",
                "tcp://localhost:7004",
                List.of("myactor")
            );

            // Qualified lookup: manager::actor
            LookupResult result = client.lookupActor("qualified_mgr::myactor");

            assertTrue(result.found(), "Qualified lookup should find actor");
            assertEquals("tcp://localhost:7004", result.endpoint());
        }
    }

    @Test
    @Order(5)
    void testAmbiguousActorLookup() throws Exception {
        // Register two managers with same actor name
        try (GlobalRegistryClient client1 = new GlobalRegistryClient(context, ADDRESS);
             GlobalRegistryClient client2 = new GlobalRegistryClient(context, ADDRESS)) {

            client1.registerManager(
                "ambig_mgr_1",
                "tcp://localhost:7010",
                List.of("shared_name")
            );

            client2.registerManager(
                "ambig_mgr_2",
                "tcp://localhost:7011",
                List.of("shared_name")
            );

            // Unqualified lookup should be ambiguous
            LookupResult result = client1.lookupActor("shared_name");

            assertFalse(result.found(), "Ambiguous lookup should not return found");
            assertTrue(result.ambiguous(), "Should be marked ambiguous");

            // Qualified lookup should work
            LookupResult qualified1 = client1.lookupActor("ambig_mgr_1::shared_name");
            assertTrue(qualified1.found());
            assertEquals("tcp://localhost:7010", qualified1.endpoint());

            LookupResult qualified2 = client1.lookupActor("ambig_mgr_2::shared_name");
            assertTrue(qualified2.found());
            assertEquals("tcp://localhost:7011", qualified2.endpoint());
        }
    }

    @Test
    @Order(6)
    void testIsSuccess() throws Exception {
        try (GlobalRegistryClient client = new GlobalRegistryClient(context, ADDRESS)) {
            client.registerManager(
                "success_test",
                "tcp://localhost:7020",
                List.of("actor")
            );

            LookupResult found = client.lookupActor("actor");
            assertTrue(found.isSuccess(), "isSuccess should be true when found");

            LookupResult notFound = client.lookupActor("missing");
            assertFalse(notFound.isSuccess(), "isSuccess should be false when not found");
        }
    }
}

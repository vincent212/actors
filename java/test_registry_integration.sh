#!/bin/bash
#
# Integration Test: Java GlobalRegistryClient with C++ GlobalRegistry
#

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ACTORS_DIR="$(dirname "$SCRIPT_DIR")"
REGISTRY_BIN="$ACTORS_DIR/cpp/global_registry"
PORT=16557
ADDRESS="tcp://localhost:$PORT"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
NC='\033[0m'

# PIDs for cleanup
PIDS=()

cleanup() {
    echo ""
    echo "Cleaning up..."
    for pid in "${PIDS[@]}"; do
        kill $pid 2>/dev/null || true
    done
    wait 2>/dev/null || true
}
trap cleanup EXIT

echo "=== Java GlobalRegistryClient Integration Test ==="
echo ""

# Check if GlobalRegistry binary exists
if [ ! -f "$REGISTRY_BIN" ]; then
    echo "Building GlobalRegistry..."
    (cd "$ACTORS_DIR/cpp" && make registry)
fi

if [ ! -f "$REGISTRY_BIN" ]; then
    echo -e "${RED}ERROR: GlobalRegistry binary not found${NC}"
    exit 1
fi

# Build Java
echo "1. Building Java actors..."
cd "$SCRIPT_DIR"
mvn -q compile
echo "   Java build complete"
echo ""

# Start GlobalRegistry
echo "2. Starting GlobalRegistry on port $PORT..."
$REGISTRY_BIN --address "tcp://*:$PORT" --heartbeat-timeout 30 --debug &
PIDS+=($!)
sleep 1
echo "   GlobalRegistry started (PID: ${PIDS[-1]})"
echo ""

# Create a simple Java test
cat > /tmp/TestRegistryClient.java << 'EOF'
import com.m2.actors.registry.GlobalRegistryClient;
import com.m2.actors.registry.LookupResult;
import org.zeromq.ZContext;
import java.util.List;

public class TestRegistryClient {
    public static void main(String[] args) throws Exception {
        String address = args.length > 0 ? args[0] : "tcp://localhost:5556";

        System.out.println("Connecting to GlobalRegistry at " + address);

        try (ZContext context = new ZContext();
             GlobalRegistryClient client = new GlobalRegistryClient(context, address)) {

            // Test 1: Register manager
            System.out.print("Test 1: Register manager... ");
            client.registerManager("java_test_manager", "tcp://localhost:7000",
                List.of("actor1", "actor2", "actor3"));
            System.out.println("PASSED");

            // Test 2: Lookup actor
            System.out.print("Test 2: Lookup actor 'actor1'... ");
            LookupResult result = client.lookupActor("actor1");
            if (result.found()) {
                System.out.println("PASSED (found at " + result.endpoint() + ")");
            } else {
                System.out.println("FAILED (not found)");
                System.exit(1);
            }

            // Test 3: Lookup non-existent actor
            System.out.print("Test 3: Lookup non-existent actor... ");
            LookupResult notFound = client.lookupActor("nonexistent");
            if (!notFound.found() && !notFound.ambiguous()) {
                System.out.println("PASSED (correctly not found)");
            } else {
                System.out.println("FAILED");
                System.exit(1);
            }

            // Test 4: Qualified lookup
            System.out.print("Test 4: Qualified lookup 'java_test_manager::actor2'... ");
            LookupResult qualified = client.lookupActor("java_test_manager::actor2");
            if (qualified.found()) {
                System.out.println("PASSED");
            } else {
                System.out.println("FAILED");
                System.exit(1);
            }

            System.out.println("");
            System.out.println("All tests PASSED!");
        }
    }
}
EOF

# Compile and run the test
echo "3. Running Java registry client tests..."
echo ""

cd "$SCRIPT_DIR"
javac -cp target/classes:target/dependency/* -d /tmp /tmp/TestRegistryClient.java

java -cp /tmp:target/classes:target/dependency/* TestRegistryClient "$ADDRESS"

echo ""
echo -e "${GREEN}=== Integration Test PASSED ===${NC}"

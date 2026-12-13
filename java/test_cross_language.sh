#!/bin/bash
#
# Cross-Language Test: Java <-> Python
#
# Tests that Java actors can send/receive messages with Python actors
# using JSON serialization over ZMQ.
#

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ACTORS_DIR="$(dirname "$SCRIPT_DIR")"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
NC='\033[0m' # No Color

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

echo "=== Java <-> Python Cross-Language Test ==="
echo ""

# Create temporary Python ponger that uses Java-compatible message types
cat > /tmp/python_ponger.py << 'EOF'
#!/usr/bin/env python3
"""
Python Ponger that uses Java-compatible message types.
"""
import sys
import json
import zmq
from signal import signal, SIGINT, SIGTERM

running = True

def signal_handler(sig, frame):
    global running
    running = False

signal(SIGINT, signal_handler)
signal(SIGTERM, signal_handler)

def main():
    context = zmq.Context()

    # PULL socket to receive messages
    receiver = context.socket(zmq.PULL)
    receiver.bind("tcp://*:6001")
    receiver.setsockopt(zmq.RCVTIMEO, 1000)

    # PUSH socket to send replies
    sender = context.socket(zmq.PUSH)

    print("[Python Ponger] Ready on tcp://*:6001")

    pong_count = 0
    connected_endpoints = set()

    while running:
        try:
            data = receiver.recv()
            msg = json.loads(data.decode('utf-8'))

            print(f"[Python Ponger] Received: {msg['message_type']}")

            if msg['message_type'] == 'PingMessage':
                ping_data = msg['message']
                count = ping_data.get('count', 0)
                sender_name = ping_data.get('sender', 'unknown')
                sender_endpoint = msg.get('sender_endpoint', '')

                print(f"[Python Ponger] Got ping #{count} from {sender_name}")

                # Connect to sender's endpoint if not already connected
                if sender_endpoint and sender_endpoint not in connected_endpoints:
                    sender.connect(sender_endpoint)
                    connected_endpoints.add(sender_endpoint)
                    print(f"[Python Ponger] Connected to {sender_endpoint}")

                # Send PongMessage back
                pong_msg = {
                    "sender_actor": "python_pong",
                    "sender_endpoint": "tcp://localhost:6001",
                    "receiver": sender_name,
                    "message_type": "PongMessage",
                    "message": {
                        "count": count,
                        "responder": "python_pong"
                    }
                }

                sender.send(json.dumps(pong_msg).encode('utf-8'))
                pong_count += 1
                print(f"[Python Ponger] Sent pong #{count}")

        except zmq.Again:
            continue
        except Exception as e:
            print(f"[Python Ponger] Error: {e}")
            break

    print(f"[Python Ponger] Shutting down. Sent {pong_count} pongs.")
    receiver.close()
    sender.close()
    context.term()

if __name__ == "__main__":
    main()
EOF

# Build Java if needed
echo "1. Building Java actors..."
cd "$SCRIPT_DIR"
mvn -q package -DskipTests
echo "   Java build complete"
echo ""

# Start Python ponger
echo "2. Starting Python ponger on port 6001..."
python3 /tmp/python_ponger.py &
PIDS+=($!)
sleep 1
echo "   Python ponger started (PID: ${PIDS[-1]})"
echo ""

# Run Java pinger
echo "3. Running Java pinger..."
echo ""

java -cp target/actors-1.0-SNAPSHOT.jar:target/dependency/* \
    com.m2.actors.examples.CrossLanguagePingPong \
    --target-endpoint tcp://localhost:6001 \
    --target python_pong \
    --pings 3 \
    --bind tcp://*:6000 &
JAVA_PID=$!
PIDS+=($JAVA_PID)

# Wait for Java to complete (with timeout)
TIMEOUT=10
for i in $(seq 1 $TIMEOUT); do
    if ! kill -0 $JAVA_PID 2>/dev/null; then
        break
    fi
    sleep 1
done

# Check if Java completed
if kill -0 $JAVA_PID 2>/dev/null; then
    echo ""
    echo -e "${RED}ERROR: Java pinger timed out after ${TIMEOUT}s${NC}"
    exit 1
fi

# Get exit code
wait $JAVA_PID
JAVA_EXIT=$?

echo ""
if [ $JAVA_EXIT -eq 0 ]; then
    echo -e "${GREEN}=== Cross-Language Test PASSED ===${NC}"
else
    echo -e "${RED}=== Cross-Language Test FAILED (exit code: $JAVA_EXIT) ===${NC}"
    exit 1
fi

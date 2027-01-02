package com.m2.actors.core;

import java.util.Map;

/**
 * Test message types for unit tests.
 */
public class TestMessages {

    public static class PingMessage implements Message {
        private final int count;

        public PingMessage() { this(0); }
        public PingMessage(int count) { this.count = count; }
        public int getCount() { return count; }
    }

    public static class PongMessage implements Message {
        private final int count;

        public PongMessage() { this(0); }
        public PongMessage(int count) { this.count = count; }
        public int getCount() { return count; }
    }

    public static class DataMessage implements Message {
        private final String value;
        private final int number;

        public DataMessage(String value, int number) {
            this.value = value;
            this.number = number;
        }

        public String getValue() { return value; }
        public int getNumber() { return number; }
    }
}

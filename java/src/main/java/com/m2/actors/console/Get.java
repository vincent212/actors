package com.m2.actors.console;

import com.m2.actors.core.Message;

import java.util.HashMap;
import java.util.Map;

/**
 * Get - Query message requesting information from an actor
 *
 * Matches Python Get and C++ frame::cons::msg::Get
 *
 * Example:
 *   Get query = new Get("status");
 *   Get pnlQuery = new Get("pnl", Map.of("owner", "SIMULATOR", "date", "2024-01-01"));
 */
public class Get implements Message {
    private String what;
    private Map<String, String> kv;

    /**
     * Create a simple query with no parameters.
     *
     * @param what Query type (e.g., "status", "pnl", "positions")
     */
    public Get(String what) {
        this.what = what;
        this.kv = new HashMap<>();
    }

    /**
     * Create a query with parameters.
     *
     * @param what Query type
     * @param kv Key-value parameters
     */
    public Get(String what, Map<String, String> kv) {
        this.what = what;
        this.kv = new HashMap<>(kv);
    }

    public String getWhat() { return what; }
    public Map<String, String> getKv() { return kv; }
}

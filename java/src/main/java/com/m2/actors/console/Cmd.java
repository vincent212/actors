package com.m2.actors.console;

import com.m2.actors.core.Message;

/**
 * Cmd - Command message for console operations
 *
 * Matches Python Cmd and C++ frame::cons::msg::Cmd
 *
 * Used by MQ0ServerActor to forward commands to ConsoleActor.
 *
 * Example:
 *   Cmd command = new Cmd("get actors");
 *   Cmd query = new Cmd("get pnl owner=SIMULATOR");
 */
public class Cmd implements Message {
    private String buf;

    /**
     * Create a command message.
     *
     * @param buf Command buffer (e.g., "get pnl owner=SIMULATOR")
     */
    public Cmd(String buf) {
        this.buf = buf;
    }

    public String getBuf() { return buf; }
}

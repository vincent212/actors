package com.m2.actors.console;

import com.m2.actors.core.Message;

/**
 * CmdR - Command response message
 *
 * Matches Python CmdR and C++ frame::cons::msg::CmdR
 *
 * Returned by ConsoleActor after processing a Cmd.
 *
 * Example:
 *   CmdR response = new CmdR(jsonResult);
 */
public class CmdR implements Message {
    private String res;

    /**
     * Create a command response.
     *
     * @param res Response result
     */
    public CmdR(String res) {
        this.res = res;
    }

    public String getRes() { return res; }
}

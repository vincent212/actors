package com.m2.actors.console;

import com.m2.actors.core.Message;

/**
 * Page - Response message containing query results
 *
 * Matches Python Page and C++ frame::cons::msg::Page
 *
 * The value can be:
 * - JSON string (modern format)
 * - Tab-delimited string (legacy format)
 * - Plain text
 *
 * Example:
 *   Page response = new Page(table.toJson(true));
 *   Page error = new Page("ERROR: Not found");
 */
public class Page implements Message {
    private String val;

    /**
     * Create a Page response.
     *
     * @param val Response value (JSON, tab-delimited, or text)
     */
    public Page(String val) {
        this.val = val;
    }

    public String getVal() { return val; }
}

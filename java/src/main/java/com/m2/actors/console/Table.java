package com.m2.actors.console;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.*;

/**
 * Table - Data table container for monitoring responses
 *
 * Supports both modern JSON format and legacy tab-delimited format.
 * Matches Python and C++ Table API for cross-language compatibility.
 *
 * Example:
 *   Table table = new Table("Actors", Arrays.asList("Name", "Type", "Queue Size"));
 *   table.addRow();
 *   table.setValue("Actor1");
 *   table.setValue("TestActor");
 *   table.setValue(0);
 *   String json = table.toJson(true);
 */
public class Table {
    private String title;
    private List<String> columns;
    private List<List<Object>> rows;
    private int currentCol = 0;

    /**
     * Create a new table with title and column names.
     *
     * @param title Table title
     * @param columns Column names
     */
    public Table(String title, List<String> columns) {
        this.title = title;
        this.columns = new ArrayList<>(columns);
        this.rows = new ArrayList<>();
    }

    /**
     * Add a new row to the table.
     * Resets column counter to 0.
     */
    public void addRow() {
        rows.add(new ArrayList<>());
        currentCol = 0;
    }

    /**
     * Set value in current column of current row.
     * Advances column counter.
     *
     * @param val Value to set (String, Integer, Double, Boolean, etc.)
     */
    public void setValue(Object val) {
        if (!rows.isEmpty()) {
            rows.get(rows.size() - 1).add(val);
            currentCol++;
        }
    }

    /**
     * Serialize table to JSON format.
     *
     * Format:
     * {
     *   "title": "Table Title",
     *   "columns": ["Col1", "Col2"],
     *   "rows": [
     *     ["val1", "val2"],
     *     ["val3", "val4"]
     *   ]
     * }
     *
     * @param pretty If true, pretty-print with indentation
     * @return JSON string
     */
    public String toJson(boolean pretty) {
        Map<String, Object> data = new HashMap<>();
        data.put("title", title);
        data.put("columns", columns);
        data.put("rows", rows);

        Gson gson = pretty ? new GsonBuilder().setPrettyPrinting().create() : new Gson();
        return gson.toJson(data);
    }

    /**
     * Serialize table to legacy tab-delimited format.
     *
     * Format:
     * Title\tCol1\tCol2\t
     * \tval1\tval2\t
     * \tval3\tval4\t
     *
     * @return Tab-delimited string
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();

        // Header line: Title\tCol1\tCol2\t...
        sb.append(title);
        for (String col : columns) {
            sb.append('\t').append(col);
        }
        sb.append('\t').append('\n');

        // Data rows: \tval1\tval2\t...
        for (List<Object> row : rows) {
            sb.append('\t');
            for (Object val : row) {
                sb.append(val).append('\t');
            }
            sb.append('\n');
        }

        return sb.toString();
    }

    // Accessors
    public String getTitle() { return title; }
    public List<String> getColumns() { return columns; }
    public int getRowCount() { return rows.size(); }
}

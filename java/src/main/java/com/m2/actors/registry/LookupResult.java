package com.m2.actors.registry;

/**
 * Result of an actor lookup from the GlobalRegistry.
 */
public class LookupResult {
    private final String actorId;
    private final boolean found;
    private final boolean ambiguous;
    private final String endpoint;
    private final String managerId;

    public LookupResult(String actorId, boolean found, boolean ambiguous,
                        String endpoint, String managerId) {
        this.actorId = actorId;
        this.found = found;
        this.ambiguous = ambiguous;
        this.endpoint = endpoint;
        this.managerId = managerId;
    }

    public String actorId() {
        return actorId;
    }

    public boolean found() {
        return found;
    }

    public boolean ambiguous() {
        return ambiguous;
    }

    public String endpoint() {
        return endpoint;
    }

    public String managerId() {
        return managerId;
    }

    /**
     * Returns true if the actor was found uniquely.
     */
    public boolean isSuccess() {
        return found && !ambiguous;
    }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

public record Membership(String id, UserCategory category, Instant from, Instant until, boolean enabled) {
    public Membership {
        if (id == null || id.isBlank() || id.trim().length() > 50 || category == null
                || category == UserCategory.OCCASIONAL || from == null || until != null && !until.isAfter(from))
            throw new IllegalArgumentException("Invalid membership ID, category or validity interval.");
        id = id.trim();
    }
    public Membership(String id, UserCategory category, Instant from, Instant until) {
        this(id, category, from, until, true);
    }
    public Instant validFrom() { return from; }
    public Instant validUntil() { return until; }
    public boolean activeAt(Instant at) {
        return enabled && !at.isBefore(from) && (until == null || at.isBefore(until));
    }
}

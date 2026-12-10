/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

public record Membership(String id, UserCategory category, Instant from, Instant until) {
    public boolean activeAt(Instant at) {
        return !at.isBefore(from) && (until == null || at.isBefore(until));
    }
}

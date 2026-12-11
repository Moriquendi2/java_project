/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

public record SettlementRecord(String plate, UserCategory category, String method, Instant recordedAt, SettlementResult result) {
    public SettlementRecord(String plate, String method, Instant recordedAt, SettlementResult result) {
        this(plate, UserCategory.OCCASIONAL, method, recordedAt, result);
    }
}

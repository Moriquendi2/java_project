/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;
import java.time.Instant;
/** An immutable payment attempt joined to its vehicle. 中文：关联车辆的不可变结算尝试。 */
public record SettlementRecord(long id, String plate, UserCategory category, String method, SettlementResult result, Instant recordedAt) { }

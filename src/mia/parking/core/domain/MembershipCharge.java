/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
/** One simulated monthly pass charge. 中文：一笔模拟月包扣费记录。 */
public record MembershipCharge(String membershipId, LocalDate periodStart, BigDecimal amount, String status, Instant recordedAt) { }

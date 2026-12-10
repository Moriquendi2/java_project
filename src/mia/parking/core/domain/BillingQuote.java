/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;
import java.math.BigDecimal;
import java.time.Duration;
/** Read-only price, without payment or gate authorization. 中文：只读报价，不代表扣费或开闸许可。 */
public record BillingQuote(String sessionId, Duration duration, BigDecimal parkingFee, BigDecimal fine, BigDecimal total, boolean estimated) { }

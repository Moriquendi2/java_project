/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.port.SettlementPolicy;

/** Existing 10-per-hour fixture, explicitly separate from B's final rates and fines.
 * 中文：保留原有每小时 10 的联调用替身；正式费率、优惠与罚款由 B 实现。
 */
public final class DemoSettlementPolicy implements SettlementPolicy {
    /** Provides the existing development fee so the C-module exit flow remains runnable.
     * 中文：提供原有演示费用，使 C 模块离场流程可以继续联调。
     */
    @Override public SettlementResult settle(ParkingSession session, List<Incident> incidents,
                                               String paymentMethod, Instant now) {
        var quote = quote(session, incidents, now);
        return new SettlementResult(session.id(), quote.parkingFee(), quote.fine(), quote.total(), true, true);
    }
    /** Read-only legacy price. 中文：只读计算旧演示费用。 */
    @Override public mia.parking.core.domain.BillingQuote quote(ParkingSession session, List<Incident> incidents, Instant now) {
        long seconds = session.parkingDurationUntil(now).getSeconds();
        BigDecimal fee = BigDecimal.valueOf(Math.max(1, (seconds + 3599) / 3600)).multiply(BigDecimal.TEN);
        return new mia.parking.core.domain.BillingQuote(session.id(), session.parkingDurationUntil(now), fee, BigDecimal.ZERO, fee, session.leftSpaceAt() == null);
    }
}

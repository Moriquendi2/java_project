/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import mia.parking.core.domain.BillingQuote;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.SettlementResult;

/** B-module boundary: receives measured stays and incidents, returns a payment decision.
 * 中文：B 模块计费边界；接收实际占用区间及异常，返回费用和支付决定。
 */
@FunctionalInterface
public interface SettlementPolicy {
    /** Prices an exit; monthly credit may authorize departure before actual collection.
     * 中文：计算出场费用，员工月结可先挂账放行；即时支付失败仍禁止放行。
     */
    SettlementResult settle(ParkingSession session, List<Incident> incidents, String paymentMethod, Instant now);

    /** Pure pricing; implementations must not authorize payment or mutate storage. */
    default BillingQuote quote(ParkingSession session, List<Incident> incidents, Instant now) {
        throw new UnsupportedOperationException("Price preview is not supported.");
    }
    default BigDecimal transportMonthlyFee() { return BigDecimal.ZERO; }

    /** Returns the payment route recorded with the settlement. */
    default String settlementMethod(ParkingSession session, String requested) {
        return requested;
    }

    /** Checks whether the user is eligible for the requested entry. */
    default boolean permitsEntry(EntryRequest entry, Instant at) {
        return true;
    }
}

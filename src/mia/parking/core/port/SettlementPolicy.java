/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.port;

import java.time.Instant;
import java.util.List;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.SettlementResult;

/** B-module boundary: receives measured stays and incidents, returns a payment decision.
 * 中文：B 模块计费边界；接收实际占用区间及异常，返回费用和支付决定。
 */
@FunctionalInterface
public interface SettlementPolicy {
    /** Prices a visit without authorizing payment. 中文：纯查询报价，不产生扣费和放行副作用。 */
    default mia.parking.core.domain.BillingQuote quote(ParkingSession session, List<Incident> incidents, Instant now) {
        throw new UnsupportedOperationException("Price preview is unavailable for this policy.");
    }
    /** Calculates and authorizes settlement; failed payment must return gateAllowed=false.
     * 中文：计算并确认结算；支付失败时必须禁止放行。
     */
    SettlementResult settle(ParkingSession session, List<Incident> incidents, String paymentMethod, Instant now);

    /** Returns the payment route recorded with the settlement. */
    default String settlementMethod(ParkingSession session, String requested) {
        return requested;
    }

    /** Checks whether the user is eligible for the requested entry. */
    default boolean permitsEntry(EntryRequest entry, Instant at) {
        return true;
    }
}

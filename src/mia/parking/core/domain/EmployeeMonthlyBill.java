/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Frozen exit charges grouped by employee and UTC exit month. 中文：按员工和 UTC 出场月归集的冻结费用。 */
public record EmployeeMonthlyBill(String membershipId, LocalDate month, List<Item> items,
                                  Status status, Instant attemptedAt, Instant paidAt, String failure) implements java.io.Serializable {
    /** Monthly collection state; OPEN includes the accumulating current month. 中文：月结状态，OPEN 包括正在累计的当月。 */
    public enum Status { OPEN, PAID, FAILED }
    /** A visit can appear in exactly one monthly bill. 中文：每次停车只能计入一张月账单。 */
    public record Item(String sessionId, String plate, BigDecimal parkingFee, BigDecimal fine, Instant exitedAt) implements java.io.Serializable { }
    /** Copies fixed line items. 中文：复制冻结明细。 */
    public EmployeeMonthlyBill { items=List.copyOf(items); }
    /** Stable debit idempotency key. 中文：稳定扣款幂等编号。 */
    public String id(){return membershipId+"@"+month;}
    /** Sums fixed parking fees. 中文：汇总已冻结停车费。 */
    public BigDecimal parkingFee(){return items.stream().map(Item::parkingFee).reduce(new BigDecimal("0.00"),BigDecimal::add);}
    /** Sums fixed fines. 中文：汇总已冻结罚款。 */
    public BigDecimal fine(){return items.stream().map(Item::fine).reduce(new BigDecimal("0.00"),BigDecimal::add);}
    /** Returns the amount collected once at month end. 中文：返回月末一次收取的总额。 */
    public BigDecimal total(){return parkingFee().add(fine());}
}

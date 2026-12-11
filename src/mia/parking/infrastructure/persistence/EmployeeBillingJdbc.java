/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import static mia.parking.infrastructure.persistence.JdbcQueries.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;
import mia.parking.core.domain.*;

/** Transaction-local employee receivables and monthly collection. 中文：事务内员工应收及月结存储。 */
final class EmployeeBillingJdbc {
    /** Utility adapter. 中文：工具适配器不实例化。 */
    private EmployeeBillingJdbc() { }
    /** Adds one frozen visit in the same transaction as its exit. 中文：在出场事务中登记唯一冻结明细。 */
    static void add(Connection connection,ParkingSession session,SettlementResult result) throws SQLException {
        LocalDate month=session.exitedAt().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
        String member=session.entry().subscriptionId();
        update(connection,"""
                INSERT INTO EMPLOYEE_MONTHLY_BILL (membership_id, period_start, status) VALUES (?, ?, 'OPEN')
                ON DUPLICATE KEY UPDATE membership_id = EMPLOYEE_MONTHLY_BILL.membership_id
                """,member,month);
        update(connection,"""
                INSERT INTO EMPLOYEE_MONTHLY_ITEM (session_id,membership_id,period_start,plate,parking_fee,fine_amount,exited_at)
                VALUES (?,?,?,?,?,?,?)
                """,session.id(),member,month,session.entry().plate(),result.parkingFee(),result.fine(),session.exitedAt());
    }
    /** Reads ledger lines rather than repricing historical visits. 中文：读取冻结明细，不对历史会话重新计价。 */
    static List<EmployeeMonthlyBill> load(Connection connection) throws SQLException {
        try {
            Map<String,List<EmployeeMonthlyBill.Item>> items=new LinkedHashMap<>();
            select(connection,"SELECT * FROM EMPLOYEE_MONTHLY_ITEM ORDER BY exited_at,session_id",row->{
                String key=row.getString("membership_id")+"@"+row.getObject("period_start",LocalDate.class);
                items.computeIfAbsent(key,ignored->new ArrayList<>()).add(new EmployeeMonthlyBill.Item(row.getString("session_id"),
                        row.getString("plate"),row.getBigDecimal("parking_fee"),row.getBigDecimal("fine_amount"),instant(row,"exited_at")));
                return key;
            });
            return select(connection,"SELECT * FROM EMPLOYEE_MONTHLY_BILL ORDER BY period_start DESC,membership_id",row->{
                String member=row.getString("membership_id");LocalDate month=row.getObject("period_start",LocalDate.class);
                return new EmployeeMonthlyBill(member,month,items.getOrDefault(member+"@"+month,List.of()),
                        EmployeeMonthlyBill.Status.valueOf(row.getString("status")),instant(row,"attempted_at"),instant(row,"paid_at"),row.getString("failure_reason"));
            });
        } catch(SQLException failure){
            if(failure.getErrorCode()==1146||failure.getErrorCode()==1054)
                throw new IllegalStateException("请备份并在目标数据库执行项目 db.sql 后重启。 Back up and execute the project db.sql for the target database before startup.",failure);
            throw failure;
        }
    }
    /** Locks one bill across the simulated debit and status update. 中文：在模拟扣款及状态更新期间锁定账单。 */
    static EmployeeMonthlyBill collect(Connection connection,String member,LocalDate month,Instant at,Predicate<EmployeeMonthlyBill> debit) throws SQLException {
        if(select(connection,"SELECT membership_id FROM EMPLOYEE_MONTHLY_BILL WHERE membership_id=? AND period_start=? FOR UPDATE",
                row->row.getString(1),member,month).isEmpty())throw new IllegalArgumentException("Unknown monthly bill.");
        EmployeeMonthlyBill bill=load(connection).stream().filter(b->b.membershipId().equals(member)&&b.month().equals(month)).findFirst().orElseThrow();
        if(bill.status()==EmployeeMonthlyBill.Status.PAID)return bill;
        boolean paid=debit.test(bill);
        update(connection,"UPDATE EMPLOYEE_MONTHLY_BILL SET status=?,attempted_at=?,paid_at=?,failure_reason=? WHERE membership_id=? AND period_start=?",
                paid?"PAID":"FAILED",at,paid?at:null,paid?null:"DEBIT_DECLINED",member,month);
        if(paid)update(connection,"""
                UPDATE SETTLEMENT s JOIN EMPLOYEE_MONTHLY_ITEM i ON s.session_id=i.session_id
                SET s.payment_state='PAID' WHERE i.membership_id=? AND i.period_start=? AND s.gate_allowed=TRUE
                """,member,month);
        return new EmployeeMonthlyBill(member,month,bill.items(),paid?EmployeeMonthlyBill.Status.PAID:EmployeeMonthlyBill.Status.FAILED,at,paid?at:null,paid?null:"DEBIT_DECLINED");
    }
}

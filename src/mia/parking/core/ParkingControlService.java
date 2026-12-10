/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import mia.parking.core.domain.DashboardSnapshot;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.EntryResult;
import mia.parking.core.domain.ExitRequest;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.PatrolReport;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.SpaceEvent;
import mia.parking.core.domain.RecoveryStatus;

/** Application boundary used by the control center and simulated devices.
 * 中文：定义控制中心和模拟设备调用的停车业务操作。
 */
public interface ParkingControlService {
    /** Reports the history source. 中文：说明历史数据是否来自持久化仓库。 */
    default boolean isPersistent() { return false; }
    /** Returns a side-effect-free price. 中文：读取无副作用的费用预览。 */
    default mia.parking.core.domain.BillingQuote getBillingQuote(String sessionId) { throw new UnsupportedOperationException(); }
    /** Lists settlement attempts in a half-open interval. 中文：查询左闭右开时间段的结算记录。 */
    default List<mia.parking.core.domain.SettlementRecord> getSettlements(Instant from, Instant to) { return List.of(); }
    /** Lists editable memberships. 中文：查询可管理的会员。 */
    default List<mia.parking.core.domain.Membership> getMemberships() { return List.of(); }
    /** Creates a new ID. 中文：新增会员，不覆盖已有编号。 */
    default void createMembership(mia.parking.core.domain.Membership member) { throw new UnsupportedOperationException(); }
    /** Updates an existing ID. 中文：修改已有会员，编号不变。 */
    default void updateMembership(mia.parking.core.domain.Membership member) { throw new UnsupportedOperationException(); }
    /** Lists monthly pass charges. 中文：查询月包扣费记录，空编号查询全部。 */
    default List<mia.parking.core.domain.MembershipCharge> getMembershipCharges(String id) { return List.of(); }
    /** Returns the configured transport monthly fee. 中文：读取机场配置的专业运输月费。 */
    default java.math.BigDecimal getTransportMonthlyFee() { return java.math.BigDecimal.ZERO; }
    /** Returns immutable airport reference data. 中文：返回不可变机场基础资料。 */
    mia.parking.core.domain.AirportLayout getAirportLayout();

    /** Returns sessions from the business source, including non-simulated visits. 中文：读取业务会话，包含非模拟器创建的车辆。 */
    List<mia.parking.core.domain.ParkingSession> getActiveSessions();

    /** Creates a session and reserves a space, or returns an unaccepted result.
     * 中文：处理入场请求、分配符合条件的车位并创建停车会话。
     */
    EntryResult handleEntry(EntryRequest request);

    /** Applies a sensor/camera arrival, departure, or failure message.
     * 中文：根据设备消息更新车位和停车会话状态。
     */
    void handleSpaceEvent(SpaceEvent event);

    /** Checks parked sessions against the shared clock. 中文：按统一时钟检查停车超时并更新核心状态。 */
    void checkTimeouts();

    /** Closes the active plate session and returns the payment and gate decision.
     * 中文：结算停车费用、结束会话并返回出口放行决定。
     */
    SettlementResult handleExit(ExitRequest request);

    /** Returns a read-only dashboard view of the current parking state.
     * 中文：汇总车位、分区和近期事件供仪表盘显示。
     */
    DashboardSnapshot getDashboardSnapshot();

    /** A null zone id means all spaces. */
    List<ParkingSpace> getSpaces(String zoneId);

    Optional<ParkingSpace> getSpaceDetails(String spaceId);

    /** Updates the space and sends the matching enable/disable device command.
     * 中文：更新车位启停状态并同步下发设备命令。
     */
    void setSpaceEnabled(String spaceId, boolean enabled);

    /**
     * 中文：将巡逻人员提交的情况记录为停车事件。
     */
    void reportPatrolFinding(PatrolReport report);

    /**
     * 中文：读取指定时间范围内的停车统计。
     */
    ParkingStatistics getStatistics(Instant from, Instant to);

    /** Saves current in-memory state through the configured snapshot adapter.
     * 中文：保存当前停车状态以供后续恢复。
     */
    void saveSnapshot();

    /** Restores state from the configured snapshot when one is available.
     * 中文：从快照存储恢复停车状态。
     */
    void restoreSnapshot();

    /** Reserves the original space before a patrol-guided parking correction.
     * 中文：巡逻引导错停整改前，保留原分配车位。
     */
    default EntryResult requestParkingCorrection(String sessionId) {
        return new EntryResult(false, sessionId, null, null, "Parking correction is not supported.");
    }

    /** Reports backup progress without exposing storage internals to the UI.
     * 中文：向界面报告备份进度。
     */
    default RecoveryStatus getRecoveryStatus() { return new RecoveryStatus(null, null, 0, "", null); }
}

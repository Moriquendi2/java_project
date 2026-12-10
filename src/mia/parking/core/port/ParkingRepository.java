/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.FlightInfo;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.domain.SettlementResult;

/** Data access boundary implemented with JDBC by the persistence owner.
 * 中文：定义停车业务的数据读取、保存和状态恢复接口。
 */
public interface ParkingRepository {
    /** Reports durable storage. 中文：标识是否为持久化仓库。 */
    default boolean isPersistent() { return false; }
    /** Lists membership reference data. 中文：读取会员资料。 */
    default List<mia.parking.core.domain.Membership> loadMemberships() { return List.of(); }
    /** Creates without replacing an existing ID. 中文：新增会员，不覆盖已有编号。 */
    default void createMembership(mia.parking.core.domain.Membership member) { throw new UnsupportedOperationException("Membership management unavailable."); }
    /** Updates an existing membership. 中文：修改已有会员。 */
    default void updateMembership(mia.parking.core.domain.Membership member) { throw new UnsupportedOperationException("Membership management unavailable."); }
    /** Reads monthly pass charges. 中文：读取月包记录。 */
    default List<mia.parking.core.domain.MembershipCharge> loadMembershipCharges(String id) { return List.of(); }
    /** Reads the configured monthly amount. 中文：读取配置月费。 */
    default java.math.BigDecimal transportMonthlyFee() { return java.math.BigDecimal.ZERO; }
    /** Validates current membership without creating a monthly charge. 中文：纯查询会员资格，不生成月费。 */
    default boolean activeMembership(mia.parking.core.domain.EntryRequest entry, Instant at) {
        return loadMemberships().stream().anyMatch(m -> m.id().equals(entry.subscriptionId()) && m.category() == entry.userCategory() && m.activeAt(at));
    }
    /** Reads immutable payment attempts. 中文：读取结算尝试历史。 */
    default List<mia.parking.core.domain.SettlementRecord> loadSettlements(Instant from, Instant to) { return List.of(); }
    /** Loads airport reference data after initialization. 中文：读取初始化后保存的机场基础资料。 */
    mia.parking.core.domain.AirportLayout loadAirportLayout();

    /** Resolves a supplied flight when schedule data is available. 中文：可用时解析航班与航站楼、计划时间。 */
    default Optional<FlightInfo> findFlight(String number) { return Optional.empty(); }

    /** Lists known flights for an airline-only destination. 中文：为仅提供航空公司的请求查询已知航班。 */
    default List<FlightInfo> findFlightsByAirline(String airline) { return List.of(); }

    /** Writes a business transition before the core publishes it. JDBC implementations should
     * override this method using one transaction. 中文：核心发布变更前写入仓库；JDBC 实现应覆盖为单个事务。
     */
    default void saveTransition(ParkingSession session, List<ParkingSpace> spaces, List<Incident> incidents) {
        if (session != null) saveSession(session);
        spaces.forEach(this::saveSpace);
        incidents.forEach(this::saveIncident);
    }

    List<ParkingSpace> loadSpaces();

    List<ParkingSession> loadActiveSessions();

    Optional<ParkingSession> findSessionById(String sessionId);

    Optional<ParkingSession> findActiveSessionByPlate(String plate);

    /**
     * 中文：按编号新增或更新停车会话。
     */
    void saveSession(ParkingSession session);

    /**
     * 中文：按编号新增或更新车位记录。
     */
    void saveSpace(ParkingSpace space);

    /**
     * 中文：创建并保存运营事件。
     */
    void saveIncident(Incident incident);

    /**
     * 中文：保存一条停车结算记录。
     */
    void saveSettlement(SettlementResult settlement);

    /** Records a refused or failed settlement attempt with the requested route. */
    default void saveSettlementAttempt(SettlementResult settlement, String method, Instant at) {
        saveSettlement(settlement);
    }

    /** Saves an exit and its settlement before publishing the new cache state. */
    default void saveExit(ParkingSession session, SettlementResult settlement, String gate, String method,
                          List<ParkingSpace> spaces, List<Incident> incidents) {
        saveSettlement(settlement);
        saveTransition(session, spaces, incidents);
    }

    /**
     * Merges restored running data; completed database history must be retained.
     * 中文：合并恢复的运行数据；必须保留数据库中已结束的历史记录。
     */
    void restoreState(ParkingStateSnapshot snapshot);

    List<Incident> loadRecentIncidents(int limit);

    /**
     * 中文：统计指定时段内的停车数据。
     */
    ParkingStatistics loadStatistics(Instant from, Instant to);
}

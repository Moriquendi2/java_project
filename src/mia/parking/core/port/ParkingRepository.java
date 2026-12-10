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
import mia.parking.core.domain.SettlementRecord;
import mia.parking.core.domain.Membership;

/** Data access boundary implemented with JDBC by the persistence owner.
 * 中文：定义停车业务的数据读取、保存和状态恢复接口。
 */
public interface ParkingRepository {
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

    default List<SettlementRecord> loadSettlements(int limit) { return List.of(); }

    default List<Membership> loadMemberships() { return List.of(); }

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

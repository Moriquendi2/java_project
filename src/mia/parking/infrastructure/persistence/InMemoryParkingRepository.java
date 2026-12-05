/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.port.ParkingRepository;

/** Sample-data repository used for development without a MySQL server.
 * 中文：在内存中提供开发和界面演示所需的停车样例数据。
 */
public final class InMemoryParkingRepository implements ParkingRepository {
    private final Map<String, ParkingSpace> spaces = new LinkedHashMap<>();
    private final Map<String, ParkingSession> sessions = new LinkedHashMap<>();
    private final List<Incident> incidents = new ArrayList<>();
    private final List<SettlementResult> settlements = new ArrayList<>();
    private final mia.parking.core.port.Clock clock;
    private final mia.parking.core.domain.AirportLayout layout;

    /** Creates the default demonstration fixture. 中文：创建默认演示样例。 */
    public InMemoryParkingRepository() {
        this(mia.parking.simulation.scenario.DemoAirports.mia(), Instant::now);
    }

    /** Keeps legacy checks compatible at the sample boundary. 中文：在样例边界兼容旧检查入口。 */
    public InMemoryParkingRepository(List<ParkingSpace> initialSpaces, mia.parking.core.port.Clock clock) {
        this(mia.parking.simulation.scenario.DemoAirports.fromSpaces(initialSpaces, null), initialSpaces, clock);
    }

    /** Seeds an explicit airport and the shared clock. 中文：注入明确的机场布局及统一时钟。 */
    public InMemoryParkingRepository(mia.parking.core.domain.AirportLayout layout, mia.parking.core.port.Clock clock) {
        this(layout, layout.initialSpaces(), clock);
    }

    /** Copies operational records independently from reference definitions. 中文：把运行记录与静态定义分开复制。 */
    private InMemoryParkingRepository(mia.parking.core.domain.AirportLayout layout, List<ParkingSpace> initialSpaces,
                                      mia.parking.core.port.Clock clock) {
        this.layout = java.util.Objects.requireNonNull(layout);
        this.clock = java.util.Objects.requireNonNull(clock);
        initialSpaces.forEach(space -> spaces.put(space.id(), space));
    }

    /** Returns this repository's immutable reference data. 中文：返回仓库的不可变基础资料。 */
    @Override public mia.parking.core.domain.AirportLayout loadAirportLayout() { return layout; }

    @Override
    public synchronized List<ParkingSpace> loadSpaces() {
        return List.copyOf(spaces.values());
    }

    @Override
    public synchronized List<ParkingSession> loadActiveSessions() {
        return sessions.values().stream().filter(session -> session.exitedAt() == null).toList();
    }

    @Override
    public synchronized Optional<ParkingSession> findSessionById(String sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    @Override
    public synchronized Optional<ParkingSession> findActiveSessionByPlate(String plate) {
        return sessions.values().stream()
                .filter(session -> session.exitedAt() == null && session.entry().plate().equalsIgnoreCase(plate))
                .findFirst();
    }

    /**
     * 中文：按编号新增或更新停车会话。
     */
    @Override
    public synchronized void saveSession(ParkingSession session) {
        sessions.put(session.id(), session);
    }

    /**
     * 中文：按编号新增或更新车位记录。
     */
    @Override
    public synchronized void saveSpace(ParkingSpace space) {
        spaces.put(space.id(), space);
    }

    /**
     * 中文：创建并保存运营事件。
     */
    @Override
    public synchronized void saveIncident(Incident incident) {
        incidents.add(incident);
    }

    /**
     * 中文：保存一条停车结算记录。
     */
    @Override
    public synchronized void saveSettlement(SettlementResult settlement) {
        settlements.add(settlement);
    }

    /**
     * 中文：使用快照恢复车位、会话和事件数据。
     */
    @Override
    public synchronized void restoreState(ParkingStateSnapshot snapshot) {
        spaces.clear();
        snapshot.spaces().forEach(space -> spaces.put(space.id(), space));
        sessions.clear();
        snapshot.sessions().forEach(session -> sessions.put(session.id(), session));
        incidents.clear();
        incidents.addAll(snapshot.incidents());
    }

    @Override
    public synchronized List<Incident> loadRecentIncidents(int limit) {
        return incidents.stream()
                .sorted(Comparator.comparing(Incident::occurredAt).reversed())
                .limit(Math.max(limit, 0))
                .toList();
    }

    /**
     * 中文：统计指定时段内的停车数据。
     */
    @Override
    public synchronized ParkingStatistics loadStatistics(Instant from, Instant to) {
        return RuntimeStatistics.calculate(from, to, clock.now(), List.copyOf(spaces.values()),
                List.copyOf(sessions.values()));
    }

}

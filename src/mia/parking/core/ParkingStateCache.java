/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import mia.parking.core.domain.*;

/** Core-owned running cache; the service lock guards each complete state transition.
 * 中文：核心持有的运行缓存；服务锁保护一次完整的状态变更。
 */
final class ParkingStateCache {
    private final Map<String, ParkingSpace> spaces = new LinkedHashMap<>();
    private final Map<String, ParkingSession> sessions = new LinkedHashMap<>();
    private final Map<String, Incident> incidents = new LinkedHashMap<>();

    /** Copies initial repository data. 中文：复制仓库中的初始运行资料。 */
    ParkingStateCache(List<ParkingSpace> spaces, List<ParkingSession> sessions, List<Incident> incidents) {
        replace(spaces, sessions, incidents);
    }

    /** Replaces all running data during recovery. 中文：恢复时整体替换运行资料。 */
    void replace(List<ParkingSpace> spaces, List<ParkingSession> sessions, List<Incident> incidents) {
        this.spaces.clear(); this.sessions.clear(); this.incidents.clear();
        spaces.forEach(this::put); sessions.forEach(this::put); incidents.forEach(this::put);
    }

    /** Returns detached space values. 中文：返回独立的车位列表。 */
    List<ParkingSpace> spaces() { return List.copyOf(spaces.values()); }
    /** Returns unfinished visits. 中文：返回未结束会话。 */
    List<ParkingSession> sessions() { return List.copyOf(sessions.values()); }
    /** Returns recorded operational events. 中文：返回缓存的运营事件。 */
    List<Incident> incidents() { return List.copyOf(incidents.values()); }
    /** Finds a space by its stable ID. 中文：按稳定编号查询车位。 */
    ParkingSpace space(String id) { return spaces.get(id); }
    /** Finds an unfinished visit by plate. 中文：按车牌查询未结束会话。 */
    Optional<ParkingSession> byPlate(String plate) {
        return sessions.values().stream().filter(s -> s.entry().plate().equalsIgnoreCase(plate)).findFirst();
    }
    /** Finds an unfinished visit by session ID. 中文：按会话编号查询未结束会话。 */
    ParkingSession session(String id) { return sessions.get(id); }
    /** Stores the latest space value. 中文：保存最新车位值。 */
    void put(ParkingSpace space) { spaces.put(space.id(), space); }
    /** Stores an unfinished visit, removing completed visits from the running cache.
     * 中文：保存未结束会话；已结束会话留在仓库并从运行缓存移除。
     */
    void put(ParkingSession session) {
        if (session.exitedAt() == null) sessions.put(session.id(), session); else sessions.remove(session.id());
    }
    /** Stores an incident without duplicating its ID. 中文：按编号保存事件，避免重复编号。 */
    void put(Incident incident) { incidents.put(incident.id(), incident); }
}

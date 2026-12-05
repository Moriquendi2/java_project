/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import mia.parking.core.domain.DashboardSnapshot;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.EntryResult;
import mia.parking.core.domain.ExitRequest;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingSpaceStatus;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.PatrolReport;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.SpaceEvent;
import mia.parking.core.domain.ZoneSnapshot;
import mia.parking.core.port.Clock;
import mia.parking.core.port.DeviceGateway;
import mia.parking.core.port.ParkingRepository;
import mia.parking.core.port.SnapshotStore;

/**
 * Small in-memory implementation for wiring the modules together during development.
 * Replace its demonstration allocation and fee rules with the completed core rules.
 */
/**
 * 中文：以简化的内存逻辑演示停车入场、设备事件、离场结算和查询流程。
 */
public final class DemoParkingControlService implements ParkingControlService {
    private final ParkingRepository repository;
    private final SnapshotStore snapshotStore;
    private final Clock clock;
    private final DeviceGateway devices;
    private final java.util.Map<String, Integer> capacityBands = new java.util.HashMap<>();

    /**
     * 中文：注入数据仓库、快照存储、统一时钟和设备适配器。
     */
    public DemoParkingControlService(ParkingRepository repository,
                                     SnapshotStore snapshotStore,
                                     Clock clock,
                                     DeviceGateway devices) {
        this.repository = repository;
        this.snapshotStore = snapshotStore;
        this.clock = clock;
        this.devices = devices;
    }

    /** Exposes immutable layout data through the business boundary. 中文：通过业务边界提供不可变布局资料。 */
    @Override public mia.parking.core.domain.AirportLayout getAirportLayout() { return repository.loadAirportLayout(); }

    /** Exposes business sessions rather than simulator-only trips. 中文：提供业务会话，而非仅模拟器的行程。 */
    @Override public synchronized List<ParkingSession> getActiveSessions() { return repository.loadActiveSessions(); }

    /**
     * 中文：处理入场请求、分配符合条件的车位并创建停车会话。
     */
    @Override
    public synchronized EntryResult handleEntry(EntryRequest request) {
        if (request == null || request.plate() == null || request.plate().isBlank()
                || repository.findActiveSessionByPlate(request.plate()).isPresent()) {
            return new EntryResult(false, null, null, null, "A unique license plate is required.");
        }
        var layout = getAirportLayout();
        if (layout.gates().stream().noneMatch(g -> g.id().equals(request.entryGateId()) && g.entryAllowed())
                || (request.terminalId() != null && !request.terminalId().isBlank()
                    && layout.terminals().stream().noneMatch(t -> t.id().equals(request.terminalId())))) {
            return new EntryResult(false, null, null, null, "Unknown destination or entry gate.");
        }
        List<ParkingSpace> spaces = repository.loadSpaces();
        java.util.Set<String> closedZones = getDashboardSnapshot().zones().stream()
                .filter(zone -> zone.occupiedSpaces() * 100L >= zone.totalSpaces() * 90L)
                .map(ZoneSnapshot::zoneId).collect(Collectors.toSet());
        Optional<ParkingSpace> available = spaces.stream()
                .filter(space -> space.enabled() && space.status() == ParkingSpaceStatus.FREE)
                .filter(space -> !closedZones.contains(space.zoneId()))
                .filter(space -> layout.reachable(request.entryGateId(), space.id(), true))
                .filter(space -> !request.accessibleSpaceRequired() || space.accessible())
                .filter(space -> !request.chargingSpaceRequired() || space.charging())
                .sorted(java.util.Comparator.comparingInt(space ->
                        space.zoneId().equals(request.preferredZoneId()) ? 0 : 1))
                .findFirst();
        if (available.isEmpty()) {
            return new EntryResult(false, null, null, null, "No matching space is available.");
        }

        Instant now = clock.now();
        ParkingSpace space = available.get();
        String sessionId = UUID.randomUUID().toString();
        repository.saveSpace(withSpaceState(space, ParkingSpaceStatus.RESERVED, request.plate(), true));
        repository.saveSession(new ParkingSession(sessionId, request, space.id(), null,
                now, null, null, null, null));
        updateCapacityAlerts();
        devices.setGateOpen(request.entryGateId(), true);
        return new EntryResult(true, sessionId, space.id(), "Follow signs to " + space.label(), "Assigned.");
    }

    /**
     * 中文：根据设备消息更新车位和停车会话状态。
     */
    @Override
    public synchronized void handleSpaceEvent(SpaceEvent event) {
        Optional<ParkingSpace> matchingSpace = repository.loadSpaces().stream()
                .filter(space -> space.id().equals(event.spaceId())).findFirst();
        if (matchingSpace.isEmpty()) {
            return;
        }
        ParkingSpace space = matchingSpace.get();

        if (event.type() == SpaceEvent.Type.DEVICE_FAILURE) {
            repository.saveSpace(withSpaceState(space, ParkingSpaceStatus.DISABLED, space.assignedPlate(), false));
            devices.setSpaceEnabled(space.id(), false);
            saveIncident(Incident.Type.DEVICE_FAILURE, "Space device reported a failure.", space, event.plate());
            updateCapacityAlerts();
            return;
        }

        Optional<ParkingSession> active = repository.findActiveSessionByPlate(event.plate());
        if (active.isEmpty()) {
            return;
        }
        ParkingSession session = active.get();
        Instant occurredAt = event.occurredAt() == null ? clock.now() : event.occurredAt();
        if (event.type() == SpaceEvent.Type.ARRIVAL) {
            if (!space.enabled() || session.parkedAt() != null
                    || (space.assignedPlate() != null && !space.assignedPlate().equalsIgnoreCase(event.plate()))) {
                return;
            }
            boolean assigned = session.assignedSpaceId().equals(space.id());
            repository.saveSpace(withSpaceState(space,
                    assigned ? ParkingSpaceStatus.OCCUPIED : ParkingSpaceStatus.MISPARKED,
                    event.plate(), space.enabled()));
            if (!assigned) {
                repository.loadSpaces().stream()
                        .filter(candidate -> candidate.id().equals(session.assignedSpaceId()))
                        .findFirst()
                        .ifPresent(candidate -> repository.saveSpace(
                                withSpaceState(candidate, candidate.enabled() ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED, null, candidate.enabled())));
                saveIncident(Incident.Type.MISPARKING, "Vehicle parked in an unassigned space.", space, event.plate());
            }
            repository.saveSession(new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(),
                    space.id(), session.enteredAt(), occurredAt, null, null, null));
        } else {
            if (!space.id().equals(session.actualSpaceId()) || session.leftSpaceAt() != null) return;
            repository.saveSpace(withSpaceState(space,
                    space.enabled() ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED, null, space.enabled()));
            repository.saveSession(new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(),
                    session.actualSpaceId(), session.enteredAt(), session.parkedAt(), occurredAt, null, null));
        }
        updateCapacityAlerts();
    }

    /**
     * 中文：结算停车费用、结束会话并返回出口放行决定。
     */
    @Override
    public synchronized SettlementResult handleExit(ExitRequest request) {
        Optional<ParkingSession> active = repository.findActiveSessionByPlate(request.plate());
        if (active.isEmpty()) {
            return new SettlementResult(null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, false);
        }

        ParkingSession session = active.get();
        if (session.parkedAt() == null || session.leftSpaceAt() == null
                || !getAirportLayout().reachable(request.exitGateId(), session.actualSpaceId(), false)) {
            return new SettlementResult(session.id(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, false);
        }
        Instant now = clock.now();
        Duration duration = Duration.between(session.parkedAt(), session.leftSpaceAt());
        long billableHours = Math.max(1, (duration.toMinutes() + 59) / 60);
        // Demonstration rate only; the parking owner implements the rates from description.md.
        BigDecimal fee = BigDecimal.valueOf(billableHours).multiply(BigDecimal.TEN);
        SettlementResult result = new SettlementResult(session.id(), fee, BigDecimal.ZERO, fee, true, true);
        repository.saveSettlement(result);
        repository.saveSession(new ParkingSession(session.id(), session.entry(), session.assignedSpaceId(),
                session.actualSpaceId(), session.enteredAt(), session.parkedAt(), session.leftSpaceAt(), now, duration));
        repository.loadSpaces().stream()
                .filter(space -> request.plate().equalsIgnoreCase(space.assignedPlate()))
                .forEach(space -> repository.saveSpace(withSpaceState(space,
                        space.enabled() ? ParkingSpaceStatus.FREE : ParkingSpaceStatus.DISABLED,
                        null, space.enabled())));
        updateCapacityAlerts();
        devices.setGateOpen(request.exitGateId(), true);
        return result;
    }

    /**
     * 中文：汇总车位、分区和近期事件供仪表盘显示。
     */
    @Override
    public synchronized DashboardSnapshot getDashboardSnapshot() {
        List<ParkingSpace> spaces = repository.loadSpaces();
        var grouped = spaces.stream().collect(Collectors.groupingBy(ParkingSpace::zoneId));
        List<ZoneSnapshot> zones = getAirportLayout().zones().stream().map(zone -> {
            List<ParkingSpace> entries = grouped.getOrDefault(zone.id(), List.of());
            int used = (int) entries.stream().filter(space -> space.status() != ParkingSpaceStatus.FREE
                    && space.status() != ParkingSpaceStatus.DISABLED).count();
            return new ZoneSnapshot(zone.id(), entries.size(), used);
        }).toList();
        return new DashboardSnapshot(clock.now(), zones, spaces,
                repository.loadRecentIncidents(Integer.MAX_VALUE), repository.loadActiveSessions().size());
    }

    @Override
    public List<ParkingSpace> getSpaces(String zoneId) {
        return repository.loadSpaces().stream()
                .filter(space -> zoneId == null || zoneId.equals(space.zoneId()))
                .toList();
    }

    @Override
    public Optional<ParkingSpace> getSpaceDetails(String spaceId) {
        return repository.loadSpaces().stream().filter(space -> space.id().equals(spaceId)).findFirst();
    }

    /**
     * 中文：更新车位启停状态并同步下发设备命令。
     */
    @Override
    public synchronized void setSpaceEnabled(String spaceId, boolean enabled) {
        repository.loadSpaces().stream().filter(space -> space.id().equals(spaceId)).findFirst().ifPresent(space -> {
            ParkingSpaceStatus status = ParkingSpaceStatus.DISABLED;
            if (enabled) {
                Optional<ParkingSession> active = repository.loadActiveSessions().stream()
                        .filter(session -> session.leftSpaceAt() == null && (space.id().equals(session.actualSpaceId())
                                || (session.parkedAt() == null && space.id().equals(session.assignedSpaceId()))))
                        .findFirst();
                status = active.map(session -> session.parkedAt() == null ? ParkingSpaceStatus.RESERVED
                        : !space.id().equals(session.assignedSpaceId()) ? ParkingSpaceStatus.MISPARKED
                        : ParkingSpaceStatus.OCCUPIED).orElse(ParkingSpaceStatus.FREE);
            }
            repository.saveSpace(withSpaceState(space, status, space.assignedPlate(), enabled));
            devices.setSpaceEnabled(spaceId, enabled);
        });
        checkTimeouts();
        updateCapacityAlerts();
    }

    /**
     * 中文：将巡逻人员提交的情况记录为停车事件。
     */
    @Override
    public void reportPatrolFinding(PatrolReport report) {
        ParkingSpace space = getSpaceDetails(report.spaceId()).orElse(null);
        saveIncident(report.type(), report.note(), space, report.plate());
    }

    /**
     * 中文：读取指定时间范围内的停车统计。
     */
    @Override
    public ParkingStatistics getStatistics(Instant from, Instant to) {
        return repository.loadStatistics(from, to);
    }

    /**
     * 中文：保存当前停车状态以供后续恢复。
     */
    @Override
    public void saveSnapshot() {
        snapshotStore.save(new ParkingStateSnapshot(clock.now(), repository.loadSpaces(),
                repository.loadActiveSessions(), repository.loadRecentIncidents(100)));
    }

    /**
     * 中文：从快照存储恢复停车状态。
     */
    @Override
    public void restoreSnapshot() {
        snapshotStore.load().ifPresent(repository::restoreState);
    }

    /** Updates overdue states once per continuous stay. 中文：按实际停入时刻检测超时，每次连续停车只发布一次。 */
    @Override
    public synchronized void checkTimeouts() {
        for (ParkingSession session : repository.loadActiveSessions()) {
            if (session.parkedAt() == null || session.leftSpaceAt() != null) continue;
            Duration allowed = session.entry().expectedDuration() == null
                    ? Duration.ofMinutes(1439) : session.entry().expectedDuration();
            if (!clock.now().isAfter(session.parkedAt().plus(allowed))) continue;
            ParkingSpace space = getSpaceDetails(session.actualSpaceId()).orElse(null);
            if (space == null) continue;
            if (space.enabled() && space.status() != ParkingSpaceStatus.OVERDUE) {
                repository.saveSpace(withSpaceState(space, ParkingSpaceStatus.OVERDUE, space.assignedPlate(), true));
            }
            boolean reported = repository.loadRecentIncidents(Integer.MAX_VALUE).stream()
                    .anyMatch(incident -> incident.type() == Incident.Type.PARKING_TIMEOUT
                            && session.entry().plate().equals(incident.plate())
                            && !incident.occurredAt().isBefore(session.parkedAt()));
            if (!reported) saveIncident(Incident.Type.PARKING_TIMEOUT, "PARKING_TIMEOUT", space, session.entry().plate());
        }
    }

    /** Publishes capacity crossings independently of UI navigation. 中文：在核心中发布容量越线告警，下降后重新布防。 */
    private void updateCapacityAlerts() {
        for (ZoneSnapshot zone : getDashboardSnapshot().zones()) {
            int band = zone.occupancyPercent() >= 90 ? 90 : zone.occupancyPercent() >= 80 ? 80 : 0;
            int previous = capacityBands.getOrDefault(zone.zoneId(), 0);
            if (zone.totalSpaces() == 0) continue;
            ParkingSpace representative = getSpaces(zone.zoneId()).getFirst();
            for (int threshold : new int[]{80, 90}) {
                if (previous < threshold && band >= threshold) {
                    saveIncident(Incident.Type.CAPACITY_WARNING, "CAPACITY_" + threshold, representative, null);
                }
            }
            capacityBands.put(zone.zoneId(), band);
        }
    }

    /** Saves a business incident. 中文：保存一条业务告警或巡逻事件。 */
    private void saveIncident(Incident.Type type, String message, ParkingSpace space, String plate) {
        repository.saveIncident(new Incident(UUID.randomUUID().toString(), type, message,
                space == null ? null : space.zoneId(), space == null ? null : space.id(), plate,
                clock.now(), false));
    }

    /**
     * 中文：复制车位记录并替换状态、车牌和启用标记。
     */
    private ParkingSpace withSpaceState(ParkingSpace space, ParkingSpaceStatus status,
                                        String plate, boolean enabled) {
        return new ParkingSpace(space.id(), space.zoneId(), space.label(), space.category(),
                space.accessible(), space.charging(), enabled, status, plate);
    }
}

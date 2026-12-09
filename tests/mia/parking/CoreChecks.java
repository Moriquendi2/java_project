/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.core.port.*;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.*;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Focused A-module acceptance checks, independent of a database or UI framework.
 * 中文：不依赖数据库和界面框架的 A 模块专项验收。
 */
public final class CoreChecks {
    private static final Instant START = Instant.parse("2026-12-08T00:00:00Z");
    private static int assertions;
    /** Prevents utility construction. 中文：禁止实例化检查入口。 */
    private CoreChecks() { }

    /** Owns one isolated paused core and its device reports. 中文：持有独立暂停的核心和设备报告。 */
    private static final class Fixture {
        final SimulationClock clock = new SimulationClock(START);
        final InMemoryParkingRepository repository;
        final SimulatedDeviceGateway devices = new SimulatedDeviceGateway();
        final DefaultParkingControlService service;
        /** Wires a supplied airport and settlement policy. 中文：装配指定机场和结算策略。 */
        Fixture(AirportLayout layout, SnapshotStore store, SettlementPolicy policy) {
            repository = new InMemoryParkingRepository(layout, clock); devices.configure(layout, clock);
            service = new DefaultParkingControlService(repository, store, clock, devices, policy);
        }
        /** Uses the small mixed-category airport. 中文：使用小型混合类别机场。 */
        Fixture() { this(mixed(), new InMemorySnapshotStore(), new DemoSettlementPolicy()); }
        /** Sends a sensor-confirmed arrival. 中文：上报传感器确认的入位。 */
        void arrive(String id, String plate) { var event = devices.detectArrival(id, plate); require(event != null, "arrival device available"); service.handleSpaceEvent(event); }
        /** Sends a sensor-confirmed departure. 中文：上报传感器确认的离位。 */
        void depart(String id, String plate) { var event = devices.detectDeparture(id, plate); require(event != null, "departure device available"); service.handleSpaceEvent(event); }
    }

    /** Runs input, allocation, state, concurrency and recovery checks. 中文：执行输入、分配、状态、并发及恢复检查。 */
    public static void main(String[] args) throws Exception {
        validation(); allocation(); concurrency(); correctionAndBilling(); reservedConflict(); timeoutsAndFailures();
        diskRecovery(); mismatch(); repeatedVisit();
        System.out.println("PASS: " + assertions + " A-module assertions (allocation, cache, correction, timeouts, disk recovery).");
    }

    /** Rejects incomplete or invalid entries before reserving any space. 中文：在预留车位前拒绝缺失或无效输入。 */
    private static void validation() {
        Fixture f = new Fixture();
        require(!f.service.handleEntry(null).accepted(), "null request");
        require(!f.service.handleEntry(request(" ", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)).accepted(), "blank plate");
        require(!f.service.handleEntry(request("EMPTY", "CAR", UserCategory.OCCASIONAL, null, null, null, null, false, false)).accepted(), "destination required");
        require(!f.service.handleEntry(request("BAD-DURATION", "CAR", UserCategory.OCCASIONAL, "T1", null, null, Duration.ZERO, false, false)).accepted(), "positive stay");
        require(!f.service.handleEntry(request("PLANE", "PLANE", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)).accepted(), "unknown size category");
        EntryResult first = f.service.handleEntry(request("  mixed-plate ", "car", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        require(first.accepted() && f.service.getActiveSessions().getFirst().entry().plate().equals("MIXED-PLATE"), "normalized plate");
        require(!f.service.handleEntry(request("mixed-PLATE", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)).accepted(), "case-independent duplicate");
        require(f.devices.displayedRoute(first.sessionId()).contains("Aisle"), "entry guidance delivered through port");
        f.service.handleSpaceEvent(null);
        require(f.service.getActiveSessions().size() == 1, "invalid input changes no sessions");
    }

    /** Exercises all exclusive categories, facilities, long stays, flights and airlines. 中文：检查专用类别、设施、长停及航班目的地。 */
    private static void allocation() {
        String[][] cases = {{"CAR", "AIRPORT_EMPLOYEE", "N6"}, {"CAR", "AIRLINE_STAFF", "N7"},
                {"MOTORCYCLE", "OCCASIONAL", "N8"}, {"VAN", "OCCASIONAL", "N9"}, {"CAR", "PROFESSIONAL_TRANSPORT", "N10"}};
        for (String[] item : cases) {
            Fixture f = new Fixture();
            require(f.service.handleEntry(request("CLASS", item[0], UserCategory.valueOf(item[1]), "T1", null, null, null, false, false))
                    .assignedSpaceId().equals(item[2]), "exclusive category " + item[1] + "/" + item[0]);
        }
        Fixture facilities = new Fixture();
        require(facilities.service.handleEntry(request("ACCESS", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, true, true)).assignedSpaceId().equals("N5"), "accessible plus charger");
        require(facilities.service.handleEntry(request("EV", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, true)).assignedSpaceId().equals("N4"), "car charger");
        Fixture longer = new Fixture();
        require(longer.service.handleEntry(request("LONG", "CAR", UserCategory.OCCASIONAL, "T1", null, null, Duration.ofDays(4), false, false)).assignedSpaceId().equals("S1"), ">3 days uses long stay");
        longer.service.setSpaceEnabled("S2", false); longer.service.setSpaceEnabled("S3", false);
        require(!longer.service.handleEntry(request("LONG-FULL", "CAR", UserCategory.OCCASIONAL, "T1", null, null, Duration.ofDays(4), false, false)).accepted(), "full long stay does not use short section");
        Fixture soon = new Fixture();
        soon.repository.putFlight(new FlightInfo("SOON", "T1", "AIR", START.plusSeconds(1800), FlightInfo.Direction.DEPARTURE));
        require(soon.service.handleEntry(request("SOON", "CAR", UserCategory.OCCASIONAL, null, "SOON", null, null, false, false)).assignedSpaceId().equals("N1"), "imminent flight near terminal");
        Fixture pickup = new Fixture();
        pickup.repository.putFlight(new FlightInfo("PICKUP", "T1", "AIR", START.plusSeconds(1800), FlightInfo.Direction.ARRIVAL));
        require(pickup.service.handleEntry(request("PICKUP", "CAR", UserCategory.OCCASIONAL, null, "PICKUP", null, null, false, false)).assignedSpaceId().equals("N3"), "pickup uses farther general space");
        Fixture airline = new Fixture();
        airline.repository.putFlight(new FlightInfo("AIR-1", "T2", "Known Airline", START.plusSeconds(1800), FlightInfo.Direction.DEPARTURE));
        var result = airline.service.handleEntry(request("AIRLINE", "CAR", UserCategory.OCCASIONAL, null, null, "Known Airline", null, false, false));
        require(result.accepted() && airline.service.getActiveSessions().getFirst().entry().terminalId().equals("T2"), "airline-only resolves destination");
        Fixture fallback = new Fixture();
        require(fallback.service.handleEntry(request("UNKNOWN-FLIGHT", "CAR", UserCategory.OCCASIONAL, null, "UNKNOWN", null, null, false, false)).accepted(), "unresolved flight has controlled fallback");
        Fixture spread = new Fixture();
        String a = spread.service.handleEntry(request("SPREAD-1", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)).assignedSpaceId();
        String b = spread.service.handleEntry(request("SPREAD-2", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)).assignedSpaceId();
        require(a.equals("N1") && b.equals("N3"), "concentrated arrivals skip adjacent spaces");
    }

    /** Submits more simultaneous arrivals than the 90-percent admission limit. 中文：并发提交超过 90% 准入容量的入场请求。 */
    private static void concurrency() throws Exception {
        Fixture f = new Fixture(plain(30), new InMemorySnapshotStore(), new DemoSettlementPolicy());
        try (ExecutorService pool = Executors.newFixedThreadPool(12)) {
            List<CompletableFuture<EntryResult>> futures = java.util.stream.IntStream.range(0, 80)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> f.service.handleEntry(request("CON-" + i, "CAR", UserCategory.OCCASIONAL,
                            "T1", null, null, null, false, false)), pool)).toList();
            List<EntryResult> accepted = futures.stream().map(CompletableFuture::join).filter(EntryResult::accepted).toList();
            require(accepted.size() == 27, "zone stops admission at 90%");
            require(accepted.stream().map(EntryResult::assignedSpaceId).distinct().count() == 27, "no concurrent double allocation");
            require(f.service.getDashboardSnapshot().recentIncidents().stream().filter(i -> i.type() == Incident.Type.CAPACITY_WARNING).count() == 2, "one alert per 80/90 crossing");
        }
        Fixture same = new Fixture(plain(30), new InMemorySnapshotStore(), new DemoSettlementPolicy());
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<CompletableFuture<EntryResult>> futures = java.util.stream.IntStream.range(0, 24).mapToObj(i ->
                    CompletableFuture.supplyAsync(() -> same.service.handleEntry(request(i % 2 == 0 ? "same" : " SAME ",
                            "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false)), pool)).toList();
            require(futures.stream().map(CompletableFuture::join).filter(EntryResult::accepted).count() == 1, "one visit for simultaneous same plate");
        }
    }

    /** Checks correction intervals and B-policy handoff with payment failure followed by retry. 中文：检查整改区间和支付失败重试的 B 策略衔接。 */
    private static void correctionAndBilling() {
        boolean[] paid = {false};
        Duration[] measured = {Duration.ZERO};
        SettlementPolicy policy = (session, incidents, method, now) -> {
            measured[0] = session.parkingDurationUntil(now);
            require(incidents.stream().anyMatch(i -> i.type() == Incident.Type.ACCESSIBLE_SPACE_VIOLATION), "B receives actual incidents");
            return new SettlementResult(session.id(), BigDecimal.TEN, BigDecimal.ONE, BigDecimal.valueOf(11), paid[0], paid[0]);
        };
        Fixture f = new Fixture(mixed(), new InMemorySnapshotStore(), policy);
        EntryResult entry = f.service.handleEntry(request("MOVE", "CAR", UserCategory.OCCASIONAL, "T1", null, null, Duration.ofHours(1), false, false));
        f.clock.advance(Duration.ofMinutes(2)); f.arrive("N5", "MOVE");
        require(f.service.getSpaceDetails("N5").orElseThrow().status() == ParkingSpaceStatus.MISPARKED, "wrong space red");
        require(f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.RESERVED, "original held for correction");
        f.service.handleSpaceEvent(new SpaceEvent(SpaceEvent.Type.ARRIVAL, "N5", "MOVE", f.clock.now()));
        require(f.service.getActiveSessions().getFirst().stays().size() == 1, "duplicate arrival idempotent");
        require(f.service.requestParkingCorrection(entry.sessionId()).accepted(), "correction authorized");
        f.clock.advance(Duration.ofMinutes(3)); f.depart("N5", "MOVE");
        require(f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.RESERVED, "held during correction drive");
        f.clock.advance(Duration.ofMinutes(2)); f.arrive(entry.assignedSpaceId(), "MOVE");
        require(f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.OCCUPIED, "corrected space occupied");
        require(f.service.getDashboardSnapshot().recentIncidents().stream().filter(i -> i.type() == Incident.Type.MISPARKING
                || i.type() == Incident.Type.ACCESSIBLE_SPACE_VIOLATION).allMatch(Incident::resolved), "sensor-confirmed correction resolves actual violation");
        f.clock.advance(Duration.ofMinutes(4)); f.depart(entry.assignedSpaceId(), "MOVE");
        require(f.service.getActiveSessions().getFirst().stays().size() == 2, "both parking intervals retained");
        require(!f.service.handleExit(new ExitRequest("MOVE", "OUT", "CASH")).gateAllowed(), "cash rejected by core");
        require(!f.service.handleExit(new ExitRequest("MOVE", "OUT", "CARD")).gateAllowed() && f.service.getActiveSessions().size() == 1, "unpaid visit retained");
        require(measured[0].equals(Duration.ofMinutes(7)), "two-minute relocation drive excluded");
        EntryResult next = f.service.handleEntry(request("NEXT", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        paid[0] = true; f.clock.advance(Duration.ofMinutes(2));
        require(f.service.handleExit(new ExitRequest("MOVE", "OUT", "CARD")).gateAllowed(), "paid retry opens exit");
        require(f.service.getSpaceDetails(next.assignedSpaceId()).orElseThrow().assignedPlate().equals("NEXT"), "prior exit preserves later reservation");
        require(f.repository.findSessionById(entry.sessionId()).orElseThrow().actualParkingDuration().equals(Duration.ofMinutes(7)), "measured duration persisted");
    }

    /** A wrong arrival can occupy another reservation without deleting its rightful visit. 中文：错停占用他人预留位时，不删除原有会话。 */
    private static void reservedConflict() {
        Fixture f = new Fixture();
        EntryResult a = f.service.handleEntry(request("A", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        EntryResult b = f.service.handleEntry(request("B", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        f.arrive(b.assignedSpaceId(), "A");
        require(f.service.getActiveSessions().size() == 2 && f.service.getActiveSessions().stream().filter(s -> s.entry().plate().equals("B")).findFirst().orElseThrow().parkedAt() == null, "reserved owner remains unfinished");
        f.depart(b.assignedSpaceId(), "A");
        require(f.service.getSpaceDetails(b.assignedSpaceId()).orElseThrow().assignedPlate().equals("B"), "rightful reservation restored after wrong car leaves");
        f.arrive(b.assignedSpaceId(), "B");
        f.service.handleSpaceEvent(new SpaceEvent(SpaceEvent.Type.DEPARTURE, b.assignedSpaceId(), "A", f.clock.now()));
        require(f.service.getSpaceDetails(b.assignedSpaceId()).orElseThrow().assignedPlate().equals("B"), "late departure cannot erase new car");
    }

    /** Detects timeouts without simulator-generated alerts and preserves disabled occupants. 中文：无需模拟器代发告警即可检测超时，并保留停用车位车辆。 */
    private static void timeoutsAndFailures() {
        Fixture f = new Fixture();
        EntryResult entry = f.service.handleEntry(request("TIME", "CAR", UserCategory.OCCASIONAL, "T1", null, null, Duration.ofMinutes(2), false, false));
        f.clock.advance(Duration.ofMinutes(30)); f.service.checkTimeouts(); f.service.checkTimeouts();
        require(count(f, Incident.Type.DRIVING_TIMEOUT) == 1, "automatic entry travel timeout deduplicated");
        f.arrive(entry.assignedSpaceId(), "TIME"); f.clock.advance(Duration.ofMinutes(2)); f.service.checkTimeouts();
        require(count(f, Incident.Type.PARKING_TIMEOUT) == 0, "exact stay boundary allowed");
        f.clock.advance(Duration.ofNanos(1)); f.service.checkTimeouts(); f.service.checkTimeouts();
        require(count(f, Incident.Type.PARKING_TIMEOUT) == 1, "parking timeout published once");
        f.service.handleSpaceEvent(f.devices.failDevice(entry.assignedSpaceId(), "SNR-" + entry.assignedSpaceId(), "TIME"));
        require(!f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().enabled(), "fault auto disables");
        boolean blocked = false;
        try { f.service.setSpaceEnabled(entry.assignedSpaceId(), true); } catch (IllegalStateException expected) { blocked = true; }
        require(blocked, "offline device cannot be enabled");
        f.devices.restartDevice("SNR-" + entry.assignedSpaceId()); f.service.setSpaceEnabled(entry.assignedSpaceId(), true);
        require(f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.OVERDUE, "reenable preserves overdue occupant");
        f.service.setSpaceEnabled(entry.assignedSpaceId(), false); f.depart(entry.assignedSpaceId(), "TIME");
        require(f.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.DISABLED, "departure does not enable disabled space");
        f.clock.advance(Duration.ofMinutes(30)); f.service.checkTimeouts();
        require(count(f, Incident.Type.DRIVING_TIMEOUT) == 2, "automatic exit travel timeout");
        Fixture transport = new Fixture();
        EntryResult pro = transport.service.handleEntry(request("PRO", "CAR", UserCategory.PROFESSIONAL_TRANSPORT, "T1", null, null, Duration.ofHours(30), false, false));
        transport.arrive(pro.assignedSpaceId(), "PRO"); transport.clock.advance(Duration.ofHours(24)); transport.service.checkTimeouts();
        require(count(transport, Incident.Type.PARKING_TIMEOUT) == 0, "professional exact 24h allowed");
        transport.clock.advance(Duration.ofSeconds(1)); transport.service.checkTimeouts();
        require(count(transport, Incident.Type.PARKING_TIMEOUT) == 1, "professional 24h ceiling");
    }

    /** Round-trips a disk checkpoint and checks an incomplete temporary write cannot replace it. 中文：磁盘往返恢复，验证未完成的临时文件不会替换检查点。 */
    private static void diskRecovery() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("out", "checks"), "a-snapshot-");
        Path file = directory.resolve("cache.snapshot");
        Fixture f = new Fixture(mixed(), new FileSnapshotStore(file), new DemoSettlementPolicy());
        EntryResult entry = f.service.handleEntry(request("DISK", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        f.arrive(entry.assignedSpaceId(), "DISK"); f.clock.advance(Duration.ofDays(7)); f.service.checkTimeouts(); f.service.saveSnapshot();
        Files.writeString(file.resolveSibling("cache.snapshot.tmp"), "incomplete interrupted write");
        ParkingStateSnapshot saved = new FileSnapshotStore(file).load().orElseThrow();
        require(saved.savedAt().equals(f.clock.now()) && saved.airportLayout().spaces().equals(mixed().spaces()), "disk time and full layout");
        Fixture restored = new Fixture(mixed(), new FileSnapshotStore(file), new DemoSettlementPolicy());
        restored.clock.restore(saved.savedAt());
        restored.devices.restoreState(saved.deviceStatuses().stream().map(s -> new DeviceSpaceStatus(s.spaceId(), s.enabled(), s.occupied(), s.plate())).toList(), saved.devices());
        restored.service.restoreSnapshot();
        require(restored.service.getActiveSessions().getFirst().id().equals(entry.sessionId()), "session ID recovered");
        require(restored.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().status() == ParkingSpaceStatus.OVERDUE, "overdue space recovered");
        require(count(restored, Incident.Type.DEVICE_FAILURE) == 0, "matching device report produces no false failure");
        restored.service.checkTimeouts(); require(count(restored, Incident.Type.PARKING_TIMEOUT) == 1, "restored alert deduplicates");
        restored.depart(entry.assignedSpaceId(), "DISK");
        require(restored.service.handleExit(new ExitRequest("DISK", "OUT", "CARD")).gateAllowed(), "restored visit can finish");
        Path corrupt = directory.resolve("corrupt.snapshot"); Files.writeString(corrupt, "broken");
        boolean rejected = false; try { new FileSnapshotStore(corrupt).load(); } catch (IllegalStateException expected) { rejected = true; }
        require(rejected, "corrupt snapshot reported instead of empty restart");
    }

    /** A live sensor mismatch must not silently erase the recovered visit. 中文：现场设备冲突不能静默抹掉恢复会话。 */
    private static void mismatch() {
        InMemorySnapshotStore store = new InMemorySnapshotStore();
        Fixture f = new Fixture(mixed(), store, new DemoSettlementPolicy());
        EntryResult entry = f.service.handleEntry(request("MISMATCH", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
        f.arrive(entry.assignedSpaceId(), "MISMATCH"); f.service.saveSnapshot();
        Fixture restarted = new Fixture(mixed(), store, new DemoSettlementPolicy()); restarted.service.restoreSnapshot();
        require(!restarted.service.getSpaceDetails(entry.assignedSpaceId()).orElseThrow().enabled(), "mismatch quarantines space");
        require(restarted.service.getActiveSessions().size() == 1 && count(restarted, Incident.Type.DEVICE_FAILURE) == 1, "mismatch preserves visit and alerts");
        boolean blocked = false;
        try { restarted.service.setSpaceEnabled(entry.assignedSpaceId(), true); } catch (IllegalStateException expected) { blocked = true; }
        require(blocked, "unresolved mismatch cannot be manually enabled");
    }

    /** Paused-time revisits remain distinct even when their event timestamps are identical.
     * 中文：即使暂停时间下事件时刻相同，两次来访也必须按会话区分。
     */
    private static void repeatedVisit() {
        Fixture f = new Fixture();
        for (int visit = 0; visit < 2; visit++) {
            EntryResult entry = f.service.handleEntry(request("RETURN", "CAR", UserCategory.OCCASIONAL, "T1", null, null, null, false, false));
            f.service.reportPatrolFinding(new PatrolReport(entry.assignedSpaceId(), "RETURN", Incident.Type.DRIVING_TIMEOUT,
                    "DRIVING_TIMEOUT_ENTRY", f.clock.now()));
            f.arrive(entry.assignedSpaceId(), "RETURN"); f.depart(entry.assignedSpaceId(), "RETURN");
            require(f.service.handleExit(new ExitRequest("RETURN", "OUT", "CARD")).gateAllowed(), "repeated visit exits");
        }
        require(count(f, Incident.Type.DRIVING_TIMEOUT) == 2, "repeat visits use session identity for anomaly deduplication");
    }

    /** Counts current dashboard anomalies. 中文：统计当前仪表盘异常。 */
    private static long count(Fixture f, Incident.Type type) { return f.service.getDashboardSnapshot().recentIncidents().stream().filter(i -> i.type() == type).count(); }
    /** Creates an entrance request with independent optional destination fields. 中文：创建目的地字段相互独立的入场请求。 */
    private static EntryRequest request(String plate, String vehicle, UserCategory user, String terminal, String flight,
                                         String airline, Duration stay, boolean accessible, boolean charging) {
        return new EntryRequest(plate, vehicle, user, null, "IN", flight, terminal, airline, stay, accessible, charging);
    }
    /** Creates a small mixed airport with known walking distances. 中文：创建步行距离明确的小型混合机场。 */
    private static AirportLayout mixed() {
        List<AirportLayout.Space> spaces = new ArrayList<>();
        ParkingSpaceCategory[] types = {ParkingSpaceCategory.GENERAL, ParkingSpaceCategory.GENERAL, ParkingSpaceCategory.GENERAL,
                ParkingSpaceCategory.GENERAL, ParkingSpaceCategory.GENERAL, ParkingSpaceCategory.EMPLOYEE_RESERVED,
                ParkingSpaceCategory.AIRLINE_RESERVED, ParkingSpaceCategory.MOTORCYCLE, ParkingSpaceCategory.COMMERCIAL,
                ParkingSpaceCategory.PROFESSIONAL_TRANSPORT};
        for (int n = 1; n <= 10; n++) spaces.add(new AirportLayout.Space("N" + n, "N", "X", "" + n, types[n - 1], false, n == 5, n == 4 || n == 5));
        for (int n = 1; n <= 3; n++) spaces.add(new AirportLayout.Space("S" + n, "S", "Y", "" + n, ParkingSpaceCategory.GENERAL, true, false, false));
        return airport(spaces);
    }
    /** Creates enough uniform spaces for concurrency checks. 中文：创建用于并发验收的普通车位。 */
    private static AirportLayout plain(int count) {
        List<AirportLayout.Space> spaces = new ArrayList<>();
        for (int n = 1; n <= count; n++) spaces.add(new AirportLayout.Space("N" + n, "N", "X", "" + n, ParkingSpaceCategory.GENERAL, false, false, false));
        return airport(spaces);
    }
    /** Builds validated reference routes for the test airport. 中文：构建测试机场的有效基础路线。 */
    private static AirportLayout airport(List<AirportLayout.Space> spaces) {
        var terminals = List.of(new AirportLayout.Terminal("T1", "Hall One"), new AirportLayout.Terminal("T2", "Hall Two"));
        var zones = List.of(new AirportLayout.Zone("N", "North", List.of("T1")), new AirportLayout.Zone("S", "South", List.of("T2")));
        var gates = List.of(new AirportLayout.Gate("IN", "Entrance", AirportLayout.GateType.ENTRY), new AirportLayout.Gate("OUT", "Exit", AirportLayout.GateType.EXIT));
        Map<String, Map<String, Integer>> walking = new LinkedHashMap<>(), driving = new LinkedHashMap<>();
        for (var s : spaces) { walking.put(s.id(), Map.of(s.zoneId().equals("N") ? "T1" : "T2", Integer.parseInt(s.number()) * 100)); driving.put(s.id(), Map.of("IN", 100, "OUT", 100)); }
        return new AirportLayout("TEST", "Acceptance Airport", terminals, zones, gates, spaces, walking, driving, Map.of(), List.of());
    }
    /** Reports one named acceptance condition. 中文：报告带名称的验收条件。 */
    private static void require(boolean condition, String name) { assertions++; if (!condition) throw new AssertionError(name); }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import mia.parking.core.DemoParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.DeviceSpaceStatus;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Dependency-free integration checks for C-module behaviour.
 * 中文：不依赖第三方测试框架的 C 模块行为集成检查。
 */
public final class ScenarioChecks {
    private static final Instant START = Instant.parse("2026-12-03T00:00:00Z");
    private static int checks;

    /** Prevents utility construction. 中文：禁止创建检查入口实例。 */
    private ScenarioChecks() { }

    /** Owns one isolated, frozen-time demonstration context. 中文：管理一个时间冻结且相互隔离的演示上下文。 */
    private static final class Fixture implements AutoCloseable {
        final SimulationClock clock = new SimulationClock(START);
        final SimulatedDeviceGateway devices = new SimulatedDeviceGateway();
        final InMemoryParkingRepository repository;
        final DemoParkingControlService service;
        final ScenarioSimulator simulator;

        /** Wires a supplied layout. 中文：装配指定布局。 */
        Fixture(List<ParkingSpace> spaces) {
            repository = new InMemoryParkingRepository(spaces, clock);
            spaces.forEach(space -> devices.reportSpaceStatus(new DeviceSpaceStatus(space.id(), true, false, null)));
            service = new DemoParkingControlService(repository, new InMemorySnapshotStore(), clock, devices);
            simulator = new ScenarioSimulator(service, devices, clock);
        }

        /** Stops the background scheduler. 中文：释放后台调度器。 */
        @Override public void close() { simulator.close(); }
    }

    /** Runs independent state, timing, layout, reporting and UI checks. 中文：运行状态、时间、布局、统计及界面检查。 */
    public static void main(String[] args) throws Exception {
        simulatedEntry();
        capacity();
        timeoutAndFault();
        reassignment();
        statistics();
        layoutAndClock();
        for (SimulationSettings.Anomaly anomaly : SimulationSettings.Anomaly.values()) scenario(anomaly);
        weightedTraffic();
        simultaneousEntries();
        checks += AirportChecks.run();
        checks += TravelFlowChecks.run();
        mia.parking.ui.ViewChecks.run();
        System.out.println("PASS: " + checks + " behavioural assertions; Swing view checks and PNG renders passed.");
    }

    /** Verifies incremental entry state, failures and scheduled lifecycle. 中文：验证追加车辆状态、拒绝路径与后续完整流程。 */
    private static void simulatedEntry() throws Exception {
        try(Fixture f=new Fixture(spaces(10))){
            var settings=new SimulationSettings(8,3600,4,2,12,100,0,0,100,SimulationSettings.Anomaly.MISPARK);
            f.simulator.configure(settings);
            EntryResult paused=f.simulator.simulateEntry();
            require(paused.accepted()&&!f.simulator.isRunning()&&f.clock.rate()==0,"paused entry stays paused");
            Instant frozen=f.clock.now();
            Thread.sleep(180);
            require(f.clock.now().equals(frozen)&&f.simulator.activeTrips().getFirst().stage()==ScenarioSimulator.TripStage.ASSIGNED,"paused entry remains visible at entrance");
            f.simulator.start();
            synchronized(f.simulator){
                var arrival=ScenarioSimulator.class.getDeclaredField("nextArrival");arrival.setAccessible(true);Object due=arrival.get(f.simulator);
                int count=f.simulator.activeVehicleCount();
                for(int i=0;i<2;i++)require(f.simulator.simulateEntry().accepted(),"running entry accepted");
                require(f.simulator.activeVehicleCount()==count+2&&f.simulator.isRunning(),"running entries append vehicles without pause");
                require(f.simulator.settings().equals(settings)&&f.clock.rate()==12,"entry preserves settings and speed");
                require(due.equals(arrival.get(f.simulator)),"entry preserves automatic arrival schedule");
                f.simulator.pause();
                // Process only scheduled movement, avoiding extra automatic arrivals from step().
                var process=ScenarioSimulator.class.getDeclaredMethod("processDueEvents");process.setAccessible(true);
                f.clock.advance(Duration.ofHours(1));process.invoke(f.simulator);
                var session=f.repository.findSessionById(paused.sessionId()).orElseThrow();
                require(session.parkedAt()!=null&&session.exitedAt()!=null,"paused entry resumes and completes scheduled lifecycle");
                require(session.assignedSpaceId().equals(session.actualSpaceId()),"normal entry ignores configured anomaly");
                require(f.repository.loadRecentIncidents(100).stream().noneMatch(i->i.type()==Incident.Type.MISPARKING),"normal entry does not inject misparking");
            }
        }
        for(boolean running:List.of(false,true))try(Fixture f=new Fixture(spaces(10))){
            f.simulator.configure(new SimulationSettings(1,3600,30,3,4,100,0,0,0,SimulationSettings.Anomaly.NONE));
            synchronized(f.simulator){
                if(running)f.simulator.start();
                require(f.simulator.simulateEntry().accepted(),"initial vehicle admitted");
                var settings=f.simulator.settings();double rate=f.clock.rate();
                EntryResult limit=f.simulator.simulateEntry();
                require(!limit.accepted()&&limit.message().contains("limit"),"concurrent limit reports cause");
                require(f.simulator.activeVehicleCount()==1&&f.simulator.isRunning()==running&&f.clock.rate()==rate&&f.simulator.settings().equals(settings),"limit rejection preserves simulation");
            }
        }
        for(boolean running:List.of(false,true))try(Fixture f=new Fixture(spaces(10))){
            synchronized(f.simulator){
                f.service.getSpaces(null).forEach(space->f.service.setSpaceEnabled(space.id(),false));
                if(running)f.simulator.start();
                EntryResult rejected=f.simulator.simulateEntry();
                require(!rejected.accepted()&&rejected.message().contains("No qualified space"),"unavailable capacity reports cause");
                require(f.simulator.activeVehicleCount()==0&&f.simulator.isRunning()==running,"capacity rejection preserves running state");
            }
        }
        try(Fixture f=new Fixture(spaces(10))){
            synchronized(f.simulator){
                for(var gate:f.service.getAirportLayout().gates())if(gate.entryAllowed())f.devices.failDevice(null,"BAR-"+gate.id(),null);
                f.simulator.start();
                EntryResult rejected=f.simulator.simulateEntry();
                require(!rejected.accepted()&&rejected.message().contains("offline"),"offline entrance reports cause");
                require(f.simulator.activeVehicleCount()==0&&f.simulator.isRunning(),"offline entrance does not pause traffic");
            }
        }
    }

    /** Checks both capacity crossings and reopening after departures. 中文：检查容量越线、禁止分配与离位后的恢复。 */
    private static void capacity() {
        try (Fixture f = new Fixture(spaces(10))) {
            for (int i = 0; i < 9; i++) {
                EntryResult result = f.service.handleEntry(request("CAP-" + i, "A", 30));
                require(result.accepted() && result.assignedSpaceId().startsWith("A-"), "preferred zone");
            }
            List<Incident> alerts = f.repository.loadRecentIncidents(100);
            require(alerts.stream().filter(item -> item.type() == Incident.Type.CAPACITY_WARNING).count() == 2, "80/90 one alert each");
            EntryResult diverted = f.service.handleEntry(request("DIVERT", "A", 30));
            require(diverted.assignedSpaceId().startsWith("B-"), "90% diverts traffic");
            f.service.handleSpaceEvent(f.devices.detectArrival("A-X01", "CAP-0"));
            f.service.handleSpaceEvent(f.devices.detectDeparture("A-X01", "CAP-0"));
            EntryResult reopened = f.service.handleEntry(request("REOPEN", "A", 30));
            require(reopened.assignedSpaceId().equals("A-X01"), "zone reopens below 90%");
            require(f.repository.loadRecentIncidents(100).stream().filter(item -> item.message().equals("CAPACITY_90")).count() == 2,
                    "downward crossing rearms 90% alert");
            require(!f.service.handleEntry(request("REOPEN", "A", 30)).accepted(), "duplicate plate rejected");
        }
    }

    /** Checks core overdue ownership and device-health separation. 中文：检查核心超时状态及设备自检、重启分离。 */
    private static void timeoutAndFault() {
        try (Fixture f = new Fixture(spaces(10))) {
            EntryResult entry = f.service.handleEntry(request("TIME", "A", 2));
            String id = entry.assignedSpaceId();
            f.service.handleSpaceEvent(f.devices.detectArrival(id, "TIME"));
            f.clock.advance(Duration.ofMinutes(2));
            f.service.checkTimeouts();
            require(f.service.getSpaceDetails(id).orElseThrow().status() == ParkingSpaceStatus.OCCUPIED, "exact duration is allowed");
            f.clock.advance(Duration.ofSeconds(1));
            f.service.checkTimeouts();
            f.service.checkTimeouts();
            require(f.service.getSpaceDetails(id).orElseThrow().status() == ParkingSpaceStatus.OVERDUE, "core owns overdue");
            require(f.repository.loadRecentIncidents(100).stream().filter(i -> i.type() == Incident.Type.PARKING_TIMEOUT).count() == 1,
                    "overstay incident deduplicated");
            f.service.handleSpaceEvent(f.devices.failDevice(id, "SNR-" + id, "TIME"));
            require(!f.devices.selfTest("SNR-" + id) && !f.devices.selfTest("SNR-" + id), "self-test cannot repair");
            require(f.devices.detectDeparture(id, "TIME") == null, "failed sensor blocks events");
            require(f.devices.restartDevice("SNR-" + id) && f.devices.selfTest("SNR-" + id), "restart repairs device");
            require(!f.service.getSpaceDetails(id).orElseThrow().enabled(), "restart cannot enable space");
            f.service.setSpaceEnabled(id, true);
            require(f.service.getSpaceDetails(id).orElseThrow().status() == ParkingSpaceStatus.OVERDUE, "recovery preserves vehicle and overdue");
            f.service.setSpaceEnabled(id, false);
            f.service.handleSpaceEvent(f.devices.detectDeparture(id, "TIME"));
            require(f.service.getSpaceDetails(id).orElseThrow().status() == ParkingSpaceStatus.DISABLED, "departure preserves manual disable");
            require(!f.devices.capturePayment("WEST", "CASH"), "cash rejected");
            f.devices.failDevice(id, "TERM-PAY-WEST", null);
            require(!f.devices.capturePayment("WEST", "CARD"), "same payment terminal id used everywhere");
        }
    }

    /** Checks that a previous vehicle's settlement cannot clear a later reservation. 中文：检查前车结算不会清空后车分配。 */
    private static void reassignment() {
        try (Fixture f = new Fixture(spaces(1))) {
            EntryResult first = f.service.handleEntry(request("FIRST", "A", 30));
            String id = first.assignedSpaceId();
            f.service.handleSpaceEvent(f.devices.detectArrival(id, "FIRST"));
            f.clock.advance(Duration.ofMinutes(1));
            f.service.handleSpaceEvent(f.devices.detectDeparture(id, "FIRST"));
            EntryResult second = f.service.handleEntry(request("SECOND", "A", 30));
            require(second.assignedSpaceId().equals(id), "released assignment reused");
            require(f.service.handleExit(new ExitRequest("FIRST", "WEST", "CARD")).gateAllowed(), "first vehicle exits");
            require("SECOND".equals(f.service.getSpaceDetails(id).orElseThrow().assignedPlate()), "later reservation preserved");
            require(!f.service.handleExit(new ExitRequest("SECOND", "WEST", "CARD")).gateAllowed(), "cannot exit before parking and departure");
        }
    }

    /** Verifies interval clipping and travel-time means against known timestamps. 中文：使用已知时间戳验证区间截取与平均通行时间。 */
    private static void statistics() {
        try (Fixture f = new Fixture(spaces(2))) {
            EntryRequest request = request("REPORT", "A", 30);
            f.repository.saveSession(new ParkingSession("REPORT", request, "A-X01", "A-X01",
                    START.plusSeconds(600), START.plusSeconds(900), START.plusSeconds(2700), START.plusSeconds(3000), Duration.ofMinutes(30)));
            ParkingStatistics stats = f.service.getStatistics(START, START.plusSeconds(7200));
            require(stats.completedSessions() == 1, "completion in range");
            near(stats.occupancySeries().getFirst().zonePercents().get("A"), 25, "hourly zone occupancy");
            near(stats.averageOccupancyPercent(), 100.0 / 24, "time-weighted whole-site occupancy");
            require(stats.averageEntryToSpace().equals(Duration.ofMinutes(5)) && stats.averageSpaceToExit().equals(Duration.ofMinutes(5)), "travel means");
            require(stats.terminalVisits().get("3") == 1 && stats.dailyTerminalVisits().size() == 1, "terminal daily visits");
            ParkingStatistics empty = f.service.getStatistics(START.plusSeconds(3600), START.plusSeconds(7200));
            require(empty.completedSessions() == 0 && empty.terminalVisits().isEmpty() && empty.averageOccupancyPercent() == 0, "query range honoured");
            ParkingStatistics clipped = f.service.getStatistics(START.plusSeconds(1800), START.plusSeconds(3600));
            near(clipped.occupancySeries().getFirst().zonePercents().get("A"), 25, "partial-hour clipping");
            boolean rejected = false;
            try { f.service.getStatistics(START, START); } catch (IllegalArgumentException expected) { rejected = true; }
            require(rejected, "invalid range rejected");
        }
    }

    /** Checks layout validation and isolated scheduled event time. 中文：检查布局校验及计划时钟的作用域。 */
    private static void layoutAndClock() {
        List<ParkingSpace> spaces = spaces(3);
        DemoLayout layout = DemoLayout.fromSpaces(spaces);
        var routes = new java.util.LinkedHashMap<>(layout.gateDistances());
        routes.put("A-X01", java.util.Map.of("WEST", 20, "EAST", 400, "SOUTH", 800));
        DemoLayout changed = new DemoLayout(spaces, routes);
        require(changed.travelMinutes("WEST", "A-X01", 10) < changed.travelMinutes("SOUTH", "A-X01", 10), "edited distances affect travel");
        routes.put("A-X01", java.util.Map.of("WEST", 0, "EAST", 1, "SOUTH", 1));
        boolean rejected = false;
        try { new DemoLayout(spaces, routes); } catch (IllegalArgumentException expected) { rejected = true; }
        require(rejected, "invalid draft rejected");
        SimulationClock clock = new SimulationClock(START);
        clock.advance(Duration.ofHours(1));
        try { clock.atTime(START, () -> { require(clock.now().equals(START), "scoped event time"); throw new IllegalStateException(); }); }
        catch (IllegalStateException expected) { }
        require(clock.now().equals(START.plusSeconds(3600)), "event time restored on exception");
    }

    /** Runs every seeded scenario twice and compares its event timeline. 中文：每个固定种子场景运行两次，比较事件时间线。 */
    private static void scenario(SimulationSettings.Anomaly anomaly) {
        List<String> first = runScenario(anomaly);
        List<String> second = runScenario(anomaly);
        require(first.equals(second), "repeatable timeline: " + anomaly);
    }

    /** Returns the normalized incident timeline of one completed scenario. 中文：返回单次完成演练的标准化事件时间线。 */
    private static List<String> runScenario(SimulationSettings.Anomaly anomaly) {
        try (Fixture f = new Fixture(new InMemoryParkingRepository().loadSpaces())) {
            require(f.simulator.startScenario(anomaly), "scenario accepted: " + anomaly);
            f.simulator.pause();
            String sessionId = f.simulator.activeTrips().getFirst().sessionId();
            for (int step = 0; step < 30 && f.simulator.activeVehicleCount() > 0; step++) f.simulator.step();
            require(f.simulator.activeVehicleCount() == 0 && f.repository.loadActiveSessions().isEmpty(), "scenario completes: " + anomaly);
            Incident.Type expected = switch (anomaly) {
                case NONE -> null; case MISPARK -> Incident.Type.MISPARKING;
                case ACCESSIBLE_SPACE_VIOLATION -> Incident.Type.ACCESSIBLE_SPACE_VIOLATION;
                case DEVICE_FAILURE -> Incident.Type.DEVICE_FAILURE; case OVERSTAY -> Incident.Type.PARKING_TIMEOUT;
                case DRIVING_TIMEOUT, EXIT_DRIVING_TIMEOUT -> Incident.Type.DRIVING_TIMEOUT;
            };
            List<Incident> incidents = f.repository.loadRecentIncidents(100);
            require(expected == null ? incidents.isEmpty() : incidents.stream().anyMatch(i -> i.type() == expected), "scenario incident: " + anomaly);
            if (anomaly == SimulationSettings.Anomaly.DEVICE_FAILURE) {
                require(f.service.getSpaces(null).stream().anyMatch(s -> s.status() == ParkingSpaceStatus.DISABLED), "fault stays disabled after exit");
            }
            ParkingSession recorded = f.repository.findSessionById(sessionId).orElseThrow();
            require(recorded.exitedAt() != null, "completion timestamp saved");
            if (anomaly == SimulationSettings.Anomaly.DRIVING_TIMEOUT || anomaly == SimulationSettings.Anomaly.EXIT_DRIVING_TIMEOUT) {
                Incident alert = incidents.stream().filter(item -> item.type() == Incident.Type.DRIVING_TIMEOUT).findFirst().orElseThrow();
                require(alert.occurredAt().isBefore(anomaly == SimulationSettings.Anomaly.DRIVING_TIMEOUT
                        ? recorded.parkedAt() : recorded.exitedAt()), "driving alert occurs before delayed arrival");
            }
            ParkingStatistics stats = f.service.getStatistics(START, START.plusSeconds(10000));
            require(!stats.averageEntryToSpace().isZero() && !stats.averageSpaceToExit().isZero(), "scheduled travel recorded");
            return incidents.stream().map(i -> i.type() + ":" + i.spaceId() + ":" + Duration.between(START, i.occurredAt()).toNanos()).toList();
        }
    }

    /** Verifies that 100% zone C traffic reaches the shared allocator. 中文：验证全 C 区权重实际传入共享分配服务。 */
    private static void weightedTraffic() {
        try (Fixture f = new Fixture(spaces(10))) {
            f.simulator.configure(new SimulationSettings(20, 1, 30, 3, 1, 0, 0, 100, 0, SimulationSettings.Anomaly.NONE));
            f.simulator.step();
            require(f.simulator.activeTrips().getFirst().assignedSpaceId().startsWith("C-"), "weighted target applied");
            for (int i = 0; i < 12; i++) f.simulator.step();
            require(f.simulator.activeVehicleCount() <= 20, "concurrency bound");
            List<ParkingSession> reserved = f.repository.loadActiveSessions().stream().filter(session -> session.leftSpaceAt() == null).toList();
            require(reserved.stream().map(ParkingSession::assignedSpaceId).distinct().count() == reserved.size(), "unique live reservations");
        }
    }

    /** Exercises simultaneous service calls at the zone admission limit. 中文：在分区准入上限附近提交并发入口请求。 */
    private static void simultaneousEntries() {
        try (Fixture f = new Fixture(spaces(10)); var executor = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            List<java.util.concurrent.CompletableFuture<EntryResult>> futures = java.util.stream.IntStream.range(0, 30)
                    .mapToObj(index -> java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> f.service.handleEntry(request("CONCURRENT-" + index, "A", 30)), executor)).toList();
            List<EntryResult> accepted = futures.stream().map(java.util.concurrent.CompletableFuture::join)
                    .filter(EntryResult::accepted).toList();
            require(accepted.size() == 27, "all zones stop admission at 90%");
            require(accepted.stream().map(EntryResult::assignedSpaceId).distinct().count() == accepted.size(),
                    "simultaneous entries never share an assignment");
        }
    }

    /** Creates three zones of plain spaces for boundary tests. 中文：创建边界检查使用的三区普通车位。 */
    private static List<ParkingSpace> spaces(int perZone) {
        List<ParkingSpace> result = new ArrayList<>();
        for (String zone : List.of("A", "B", "C")) for (int number = 1; number <= perZone; number++) {
            String id = zone + "-X" + String.format(java.util.Locale.ROOT, "%02d", number);
            result.add(new ParkingSpace(id, zone, id, ParkingSpaceCategory.GENERAL, false, false, true, ParkingSpaceStatus.FREE, null));
        }
        return result;
    }

    /** Creates a destination-bearing entrance request. 中文：创建包含目的地的入口请求。 */
    private static EntryRequest request(String plate, String preferred, int minutes) {
        return new EntryRequest(plate, "CAR", UserCategory.OCCASIONAL, null, "WEST", "MI208", "3", "MIA AIR",
                Duration.ofMinutes(minutes), false, false, preferred);
    }

    /** Checks a numerical result with a small rounding tolerance. 中文：检查浮点结果并允许微小舍入误差。 */
    private static void near(double actual, double expected, String message) { require(Math.abs(actual - expected) < 0.0001, message); }

    /** Fails immediately with an actionable assertion name. 中文：断言失败时立即报告具体检查项。 */
    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

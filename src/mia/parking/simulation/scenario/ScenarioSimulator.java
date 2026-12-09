/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.scenario;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.EntryResult;
import mia.parking.core.domain.ExitRequest;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingSpaceStatus;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.PatrolReport;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.SpaceEvent;
import mia.parking.core.domain.UserCategory;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;

/** Drives repeatable vehicle flows through simulated devices and the shared service.
 * 中文：按统一模拟时钟驱动入场、停车、设备事件和离场流程。
 */
public final class ScenarioSimulator implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(ScenarioSimulator.class.getName());
    private record Event(Instant at, long order, String plate, Runnable action) { }

    /** Editable flight metadata used for generated trips. 中文：自动仿真使用的航班演示资料。 */
    public record DemoFlight(String flightNumber, String terminalId, String airline) {
        public DemoFlight {
            flightNumber = flightNumber == null ? "" : flightNumber.trim();
            terminalId = terminalId == null ? "" : terminalId.trim();
            airline = airline == null ? "" : airline.trim();
            if (flightNumber.isEmpty() || airline.isEmpty() || terminalId.isEmpty()) {
                throw new IllegalArgumentException("Flight number, airline, and a valid terminal are required.");
            }
        }
    }

    /** Current stage of a vehicle shown by the live flow console. 中文：控制台车辆流程阶段。 */
    public enum TripStage { ASSIGNED, PARKED, DEPARTING, PAYMENT }

    /** Immutable live-session data for the vehicle console. 中文：车辆控制台使用的只读会话快照。 */
    public record VehicleTrip(String sessionId, String plate, UserCategory userCategory,
                              String flightNumber, String terminalId, String airline,
                              String assignedSpaceId, String actualSpaceId, String preferredZoneId,
                              int entryTravelMinutes, int exitTravelMinutes,
                              TripStage stage, Instant enteredAt, String entryGateId, String exitGateId,
                              Instant stageStartedAt) { }

    private static final class Trip {
        private final EntryRequest entry;
        private final String sessionId;
        private final String assignedSpaceId;
        private final String preferredZoneId;
        private final Instant enteredAt;
        private int entryTravelMinutes;
        private int exitTravelMinutes;
        private String actualSpaceId;
        private String exitGateId;
        private Instant stageStartedAt;
        private TripStage stage = TripStage.ASSIGNED;

        private Trip(EntryRequest entry, EntryResult result, String preferredZoneId, Instant enteredAt) {
            this.entry = entry;
            this.sessionId = result.sessionId();
            this.assignedSpaceId = result.assignedSpaceId();
            this.preferredZoneId = preferredZoneId;
            this.enteredAt = enteredAt;
            this.stageStartedAt = enteredAt;
        }

        private VehicleTrip snapshot() {
            return new VehicleTrip(sessionId, entry.plate(), entry.userCategory(), entry.flightNumber(),
                    entry.terminalId(), entry.airline(), assignedSpaceId, actualSpaceId,
                    preferredZoneId, entryTravelMinutes, exitTravelMinutes, stage, enteredAt,
                    entry.entryGateId(), exitGateId, stageStartedAt);
        }
    }

    private final ParkingControlService service;
    private final SimulatedDeviceGateway devices;
    private final SimulationClock clock;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "mia-scenario-simulator");
        thread.setDaemon(true);
        return thread;
    });
    private final PriorityQueue<Event> events = new PriorityQueue<>(Comparator.comparing(Event::at).thenComparingLong(Event::order));
    private final List<String> activePlates = new ArrayList<>();
    private final Map<String, Trip> tripsBySession = new LinkedHashMap<>();
    private final AirportLayout layout;
    private long eventOrder;
    private final AtomicInteger sequence = new AtomicInteger(1200);
    private final Random random = new Random(7);
    private SimulationSettings settings = SimulationSettings.defaults();
    private DemoFlight demoFlight = new DemoFlight("MI208", "3", "MIA AIR");
    private Instant nextArrival = Instant.MAX;
    private boolean running;
    private boolean singleScenario;

    /** Connects the simulator to the service, device adapter, and shared clock. 中文：注入场景模拟所需的共享组件。 */
    public ScenarioSimulator(ParkingControlService service, SimulatedDeviceGateway devices, SimulationClock clock) {
        this(service, devices, clock, service.getAirportLayout());
    }

    /** Uses editable runtime distances. 中文：使用可编辑的运行时路线距离。 */
    public ScenarioSimulator(ParkingControlService service, SimulatedDeviceGateway devices,
                             SimulationClock clock, DemoLayout layout) {
        this(service, devices, clock, layout.airportLayout());
    }

    /** Connects the shared airport contract. 中文：接入共享机场布局契约。 */
    public ScenarioSimulator(ParkingControlService service, SimulatedDeviceGateway devices,
                             SimulationClock clock, AirportLayout layout) {
        this.service = service;
        this.devices = devices;
        this.clock = clock;
        this.layout = layout;
        devices.configure(layout, clock);
        var weights = new LinkedHashMap<String, Integer>();
        layout.zones().forEach(zone -> weights.put(zone.id(), 1));
        settings = new SimulationSettings(8, 8, 30, 3, 4, weights, 10, SimulationSettings.Anomaly.MISPARK);
        if (!layout.terminals().isEmpty()) demoFlight = new DemoFlight("DEMO208", layout.terminals().getFirst().id(), layout.name());
        executor.scheduleAtFixedRate(this::tickSafely, 150, 150, TimeUnit.MILLISECONDS);
    }

    /** Starts automated arrivals at the selected simulated-time rate. 中文：按当前设置启动自动车辆流。 */
    public synchronized void start() {
        singleScenario = false;
        running = true;
        clock.setRate(settings.timeMultiplier());
        nextArrival = clock.now();
    }

    /** Pauses arrivals and the shared simulated clock. 中文：暂停车辆流和模拟时钟。 */
    public synchronized void pause() {
        running = false;
        clock.setRate(0);
    }

    /** Advances five simulated minutes and runs any due events. 中文：单步推进五分钟并处理到期事件。 */
    public synchronized void step() {
        boolean wasSingleScenario = singleScenario;
        running = false;
        clock.setRate(0);
        clock.advance(Duration.ofMinutes(5));
        processDueEvents();
        if (!wasSingleScenario && activePlates.size() < settings.maxConcurrentVehicles()) {
            createTrip();
        }
    }

    /** Starts one deterministic flow with visible route-time variation. 中文：启动路线时长可区分的固定参数单车演练。 */
    public synchronized boolean startScenario(SimulationSettings.Anomaly anomaly) {
        if (anomaly == null) return false;
        List<ParkingSpace> free = service.getSpaces(null).stream()
                .filter(space -> space.enabled() && space.status() == ParkingSpaceStatus.FREE).toList();
        if ((anomaly == SimulationSettings.Anomaly.MISPARK && free.size() < 2)
                || (anomaly == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION
                    && free.stream().noneMatch(ParkingSpace::accessible))) return false;
        SimulationSettings current = settings;
        settings = new SimulationSettings(Math.max(1, activePlates.size() + 1), 3600, 4, 6, 12,
                current.zoneWeights(),
                anomaly == SimulationSettings.Anomaly.NONE ? 0 : 100, anomaly);
        random.setSeed(7);
        singleScenario = true;
        running = true;
        Instant started = clock.now();
        nextArrival = Instant.MAX;
        int previousCount = activePlates.size();
        clock.atTime(started, this::createTrip);
        clock.setRate(settings.timeMultiplier());
        if (activePlates.size() == previousCount) {
            running = false;
            singleScenario = false;
            clock.setRate(0);
            return false;
        }
        return true;
    }

    /** Updates traffic controls without discarding active trips. 中文：修改仿真参数并保留进行中的车辆。 */
    public synchronized void configure(SimulationSettings newSettings) {
        Map<String, Integer> weights = new LinkedHashMap<>();
        layout.zones().forEach(zone -> weights.put(zone.id(), newSettings.zoneWeights().getOrDefault(zone.id(), 0)));
        settings = new SimulationSettings(newSettings.maxConcurrentVehicles(), newSettings.arrivalIntervalSeconds(),
                newSettings.parkingDurationMinutes(), newSettings.travelDurationMinutes(), newSettings.timeMultiplier(),
                weights, newSettings.anomalyPercent(), newSettings.anomaly());
        if (running) {
            clock.setRate(settings.timeMultiplier());
        }
    }

    /** Returns the current immutable configuration. 中文：返回当前仿真参数。 */
    public synchronized SimulationSettings settings() {
        return settings;
    }

    /** Returns current flight metadata for generated trips. 中文：读取自动仿真的当前航班资料。 */
    public synchronized DemoFlight demoFlight() {
        return demoFlight;
    }

    /** Replaces flight metadata used by future generated trips. 中文：更新后续自动仿真车辆使用的航班资料。 */
    public synchronized void configureDemoFlight(DemoFlight flight) {
        if (flight == null || layout.terminals().stream().noneMatch(t -> t.id().equals(flight.terminalId()))) {
            throw new IllegalArgumentException("Flight data is required.");
        }
        demoFlight = flight;
    }

    /** Returns whether automatic traffic generation is active. 中文：查询仿真是否正在自动运行。 */
    public synchronized boolean isRunning() {
        return running;
    }

    /** Returns the number of vehicles not yet through the exit. 中文：返回尚未离场的模拟车辆数。 */
    public synchronized int activeVehicleCount() {
        return activePlates.size();
    }

    /** Returns active sessions in latest-entry-first order. 中文：按入场时间倒序返回活动车辆。 */
    public synchronized List<VehicleTrip> activeTrips() {
        return tripsBySession.values().stream().map(Trip::snapshot)
                .sorted(Comparator.comparing(VehicleTrip::enteredAt).reversed()).toList();
    }

    /** Rebuilds manual device-flow controls for sessions restored after a JVM crash.
     * 中文：重启后把恢复的未结束会话重新接入可手动推进的设备流程。
     */
    public synchronized void restoreActiveTrips() {
        for (ParkingSession session : service.getActiveSessions()) {
            if (tripsBySession.containsKey(session.id())) continue;
            EntryResult assignment = new EntryResult(true, session.id(), session.assignedSpaceId(), null, "Restored");
            Trip trip = new Trip(session.entry(), assignment, session.entry().preferredZoneId(), session.enteredAt());
            trip.actualSpaceId = session.actualSpaceId();
            if (session.parkedAt() != null && session.leftSpaceAt() == null) {
                trip.stage = TripStage.PARKED;
                trip.stageStartedAt = session.parkedAt();
            } else if (session.leftSpaceAt() != null && session.relocating()) {
                trip.stage = TripStage.ASSIGNED;
                trip.stageStartedAt = session.leftSpaceAt();
            } else if (session.leftSpaceAt() != null) {
                trip.stage = TripStage.DEPARTING;
                trip.stageStartedAt = session.leftSpaceAt();
                var exits = layout.gatesFor(session.actualSpaceId(), false);
                if (!exits.isEmpty()) trip.exitGateId = exits.getFirst().id();
            }
            tripsBySession.put(session.id(), trip);
            activePlates.add(session.entry().plate());
        }
    }

    /** Reads the core-owned overdue state. 中文：读取核心维护的车位超时状态。 */
    public synchronized boolean isOverdue(String spaceId) {
        return service.getSpaceDetails(spaceId).map(space -> space.status() == ParkingSpaceStatus.OVERDUE).orElse(false);
    }

    /** Registers a manually entered vehicle through the simulated gate and service. 中文：通过模拟闸机和业务服务登记车辆。 */
    public synchronized EntryResult registerVehicle(EntryRequest request) {
        return registerVehicle(request, request == null ? null : request.preferredZoneId());
    }

    /** Registers a vehicle and records its weighted zone target for core integration. 中文：登记车辆并记录分区权重选出的目标区。 */
    private synchronized EntryResult registerVehicle(EntryRequest request, String preferredZoneId) {
        if (request == null || request.plate() == null || request.plate().isBlank()) {
            return rejectedEntry("License plate is required.");
        }
        if (activePlates.size() >= settings.maxConcurrentVehicles()) {
            return rejectedEntry("The configured concurrent vehicle limit has been reached.");
        }
        if (activePlates.stream().anyMatch(plate -> plate.equalsIgnoreCase(request.plate()))) {
            return rejectedEntry("This vehicle already has an active session.");
        }
        EntryRequest captured = devices.captureEntry(request);
        if (captured == null) {
            return rejectedEntry("The selected entry gate or terminal is offline.");
        }
        EntryRequest targeted = new EntryRequest(captured.plate(), captured.vehicleType(), captured.userCategory(),
                captured.subscriptionId(), captured.entryGateId(), captured.flightNumber(), captured.terminalId(),
                captured.airline(), captured.expectedDuration(), captured.accessibleSpaceRequired(),
                captured.chargingSpaceRequired(), preferredZoneId);
        EntryResult result = service.handleEntry(targeted);
        if (!result.accepted()) {
            return result;
        }
        devices.displayRoute(result.sessionId(), result.route());
        trackTrip(targeted, result, preferredZoneId);
        return result;
    }

    /** Confirms the assigned parking sensor event. 中文：确认车辆到达分配车位。 */
    public synchronized boolean confirmArrival(String sessionId) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.ASSIGNED) {
            return false;
        }
        SpaceEvent event = devices.detectArrival(trip.assignedSpaceId, trip.entry.plate());
        if (event == null) {
            return false;
        }
        service.handleSpaceEvent(event);
        trip.actualSpaceId = trip.assignedSpaceId;
        trip.stage = TripStage.PARKED;
        trip.stageStartedAt = clock.now();
        return true;
    }

    /** Confirms departure from the occupied space. 中文：确认车辆离开车位。 */
    public synchronized boolean departVehicle(String sessionId) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.PARKED || trip.actualSpaceId == null) {
            return false;
        }
        SpaceEvent event = devices.detectDeparture(trip.actualSpaceId, trip.entry.plate());
        if (event == null) {
            return false;
        }
        service.handleSpaceEvent(event);
        trip.stage = TripStage.DEPARTING;
        trip.stageStartedAt = clock.now();
        var exits = layout.gatesFor(trip.actualSpaceId, false);
        if (!exits.isEmpty()) {
            trip.exitGateId = exits.getFirst().id();
            trip.exitTravelMinutes = layout.travelMinutes(trip.exitGateId, trip.actualSpaceId, settings.travelDurationMinutes());
        }
        return true;
    }

    /** Executes a patrol-guided correction through departure and arrival device events.
     * 中文：通过真实模拟设备的离位和入位事件完成巡逻引导的错停整改。
     */
    public synchronized boolean correctMisparking(String sessionId) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.PARKED || trip.actualSpaceId == null
                || trip.assignedSpaceId.equals(trip.actualSpaceId)) return false;
        if (!service.requestParkingCorrection(sessionId).accepted()) return false;
        events.removeIf(event -> trip.entry.plate().equals(event.plate()));
        SpaceEvent departure = devices.detectDeparture(trip.actualSpaceId, trip.entry.plate());
        if (departure == null) return false;
        service.handleSpaceEvent(departure);
        SpaceEvent arrival = devices.detectArrival(trip.assignedSpaceId, trip.entry.plate());
        if (arrival == null) {
            trip.stage = TripStage.ASSIGNED;
            return false;
        }
        service.handleSpaceEvent(arrival);
        trip.actualSpaceId = trip.assignedSpaceId;
        trip.stageStartedAt = clock.now();
        return true;
    }

    /** Marks arrival at an exit gate. 中文：将车辆推进到出口待结算阶段。 */
    public synchronized boolean arriveAtExit(String sessionId) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.DEPARTING) {
            return false;
        }
        trip.stage = TripStage.PAYMENT;
        trip.stageStartedAt = clock.now();
        return true;
    }

    /** Captures digital payment and closes the parking session. 中文：采集数字支付并关闭停车会话。 */
    public synchronized SettlementResult payAndExit(String sessionId, String exitGateId, String paymentMethod) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.PAYMENT) {
            return rejectedSettlement(sessionId);
        }
        if (!layout.reachable(exitGateId, trip.actualSpaceId, false)) return rejectedSettlement(sessionId);
        trip.exitGateId = exitGateId;
        ExitRequest request = devices.captureExit(new ExitRequest(trip.entry.plate(), exitGateId, paymentMethod));
        boolean automaticDebit = trip.entry.userCategory() != mia.parking.core.domain.UserCategory.OCCASIONAL
                && java.util.Set.of("AUTO", "CARD", "MOBILE", "SUBSCRIPTION")
                .contains(paymentMethod == null ? "" : paymentMethod);
        if (request == null || !automaticDebit && !devices.capturePayment(exitGateId, paymentMethod)) {
            return rejectedSettlement(sessionId);
        }
        SettlementResult result = service.handleExit(request);
        if (result.gateAllowed()) {
            forgetTrip(trip);
            if (singleScenario && activePlates.isEmpty()) {
                singleScenario = false;
                running = false;
                clock.setRate(0);
            }
        }
        return result;
    }

    private EntryResult rejectedEntry(String message) {
        return new EntryResult(false, null, null, null, message);
    }

    private SettlementResult rejectedSettlement(String sessionId) {
        return new SettlementResult(sessionId, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO, false, false);
    }

    private void trackTrip(EntryRequest request, EntryResult result, String preferredZoneId) {
        Trip trip = new Trip(request, result, preferredZoneId, clock.now());
        tripsBySession.put(trip.sessionId, trip);
        trip.entryTravelMinutes = layout.travelMinutes(request.entryGateId(), result.assignedSpaceId(), settings.travelDurationMinutes());
        activePlates.add(request.plate());
    }

    private void forgetTrip(Trip trip) {
        events.removeIf(event -> event.plate().equals(trip.entry.plate()));
        tripsBySession.remove(trip.sessionId);
        activePlates.remove(trip.entry.plate());
    }

    private Trip activeTrip(String plate) {
        return tripsBySession.values().stream().filter(trip -> trip.entry.plate().equals(plate))
                .findFirst().orElse(null);
    }

    /** Creates one entry and schedules its later device events. 中文：提交一次入场采集并安排后续设备事件。 */
    private void createTrip() {
        SimulationSettings tripSettings = settings;
        String plate = layout.id() + "-" + sequence.incrementAndGet();
        var entries = layout.gates().stream().filter(AirportLayout.Gate::entryAllowed)
                .filter(g -> devices.isDeviceOnline("BAR-" + g.id())).toList();
        if (entries.isEmpty() || layout.zones().isEmpty()) return;
        String gate = entries.get(random.nextInt(entries.size())).id();
        boolean inject = tripSettings.anomaly() != SimulationSettings.Anomaly.NONE
                && random.nextInt(100) < tripSettings.anomalyPercent();
        int declaredStay = inject && tripSettings.anomaly() == SimulationSettings.Anomaly.OVERSTAY
                ? Math.max(1, tripSettings.parkingDurationMinutes() / 2) : tripSettings.parkingDurationMinutes();
        boolean drivingTimeout = inject && tripSettings.anomaly() == SimulationSettings.Anomaly.DRIVING_TIMEOUT;
        boolean exitDrivingTimeout = inject
                && tripSettings.anomaly() == SimulationSettings.Anomaly.EXIT_DRIVING_TIMEOUT;
        EntryRequest request = new EntryRequest(plate, "CAR", UserCategory.OCCASIONAL, null,
                gate, demoFlight.flightNumber(), demoFlight.terminalId(), demoFlight.airline(),
                Duration.ofMinutes(declaredStay), false, false);
        String preferredZone = choosePreferredZone(tripSettings);
        EntryResult result = registerVehicle(request, preferredZone);
        if (!result.accepted()) {
            return;
        }
        String assigned = result.assignedSpaceId();
        String actual = assigned;
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.MISPARK) {
            actual = alternateFreeSpace(assigned);
        } else if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION) {
            actual = alternateAccessibleSpace(assigned);
        }
        String actualSpace = actual;
        int expectedTravelMinutes = layout.travelMinutes(
                gate, assigned, tripSettings.travelDurationMinutes());
        Trip trip = activeTrip(plate);
        if (trip != null) {
            trip.entryTravelMinutes = expectedTravelMinutes;
        }
        int travelMinutes = expectedTravelMinutes * (drivingTimeout ? 2 : 1);
        Instant arrivalAt = clock.now().plus(Duration.ofMinutes(travelMinutes));
        if (drivingTimeout) scheduleDrivingAlert(plate, assigned, expectedTravelMinutes, true);
        schedule(arrivalAt, plate, () -> arrive(plate, assigned, actualSpace, inject,
                exitDrivingTimeout, tripSettings));
    }

    /** Confirms parking and schedules departure, timeout, or device-failure follow-up. 中文：处理入位事件并安排停车后的流程。 */
    private void arrive(String plate, String assigned, String actual, boolean inject,
                        boolean exitDrivingTimeout, SimulationSettings tripSettings) {
        Trip trip = activeTrip(plate);
        if (trip == null || trip.stage != TripStage.ASSIGNED) {
            return;
        }
        ParkingSpace target = service.getSpaceDetails(actual).orElse(null);
        if (target == null || !target.enabled()) return;
        if (!actual.equals(assigned) && target.status() != ParkingSpaceStatus.FREE) {
            actual = tripSettings.anomaly() == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION
                    ? alternateAccessibleSpace(assigned) : alternateFreeSpace(assigned);
        }
        final String parkedSpace = actual;
        SpaceEvent event = devices.detectArrival(actual, plate);
        if (event == null) {
            return;
        }
        service.handleSpaceEvent(event);
        trip.actualSpaceId = actual;
        trip.stage = TripStage.PARKED;
        trip.stageStartedAt = clock.now();
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION
                && service.getSpaceDetails(actual).orElseThrow().accessible()) {
            service.reportPatrolFinding(new PatrolReport(actual, plate, Incident.Type.ACCESSIBLE_SPACE_VIOLATION,
                    "Vehicle occupied an accessible space without an accessibility requirement.", clock.now()));
        }
        Instant leaveAt = clock.now().plus(Duration.ofMinutes(tripSettings.parkingDurationMinutes()));
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.OVERSTAY) {
            int declaredMinutes = Math.max(1, tripSettings.parkingDurationMinutes() / 2);
            Instant alertAt = clock.now().plus(Duration.ofMinutes(declaredMinutes));
            schedule(alertAt.plusNanos(1), plate, service::checkTimeouts);
            leaveAt = clock.now().plus(Duration.ofMinutes(tripSettings.parkingDurationMinutes() + 2L));
        }
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.DEVICE_FAILURE) {
            Instant failureAt = clock.now().plus(Duration.ofMinutes(1));
            schedule(failureAt, plate, () -> failAndExit(plate, parkedSpace, tripSettings));
        } else {
            schedule(leaveAt, plate, () -> depart(plate, parkedSpace, exitDrivingTimeout, tripSettings));
        }
    }

    /** Reports device failure and completes the demo trip through a manual patrol departure. 中文：模拟设备故障并由巡逻流程完成离位。 */
    private void failAndExit(String plate, String spaceId, SimulationSettings tripSettings) {
        Trip trip = activeTrip(plate);
        if (trip == null || trip.stage != TripStage.PARKED) {
            return;
        }
        SpaceEvent failure = devices.failDevice(spaceId, "SNR-" + spaceId, plate);
        service.handleSpaceEvent(failure);
        service.reportPatrolFinding(new PatrolReport(spaceId, plate, Incident.Type.PATROL_REPORT,
                "Patrol confirmed the vehicle and cleared the failed sensor lane.", clock.now()));
        devices.reportSpaceStatus(new mia.parking.core.port.DeviceSpaceStatus(spaceId, false, false, null));
        service.handleSpaceEvent(new SpaceEvent(SpaceEvent.Type.DEPARTURE, spaceId, plate, clock.now()));
        trip.stage = TripStage.DEPARTING;
        trip.stageStartedAt = clock.now();
        service.setSpaceEnabled(spaceId, false);
        scheduleExit(plate, false, spaceId, tripSettings);
    }

    /** Sends a departure sensor event and queues the exit gate event. 中文：提交驶离事件并安排出口流程。 */
    private void depart(String plate, String spaceId, boolean drivingTimeout, SimulationSettings tripSettings) {
        Trip trip = activeTrip(plate);
        if (trip == null || trip.stage != TripStage.PARKED) {
            return;
        }
        SpaceEvent event = devices.detectDeparture(spaceId, plate);
        if (event == null) return;
        service.handleSpaceEvent(event);
        trip.stage = TripStage.DEPARTING;
        trip.stageStartedAt = clock.now();
        scheduleExit(plate, drivingTimeout, spaceId, tripSettings);
    }

    /** Captures digital payment and completes the exit request. 中文：采集数字支付并完成出场请求。 */
    private void scheduleExit(String plate, boolean drivingTimeout, String spaceId, SimulationSettings tripSettings) {
        var exits = layout.gatesFor(spaceId, false);
        if (exits.isEmpty()) return;
        String gate = exits.get(random.nextInt(exits.size())).id();
        int expectedTravelMinutes = layout.travelMinutes(
                gate, spaceId, tripSettings.travelDurationMinutes());
        int travelMinutes = expectedTravelMinutes * (drivingTimeout ? 2 : 1);
        Trip departingTrip = activeTrip(plate);
        if (departingTrip != null) {
            departingTrip.exitTravelMinutes = expectedTravelMinutes;
            departingTrip.exitGateId = gate;
        }
        if (drivingTimeout) scheduleDrivingAlert(plate, spaceId, expectedTravelMinutes, false);
        schedule(clock.now().plus(Duration.ofMinutes(travelMinutes)), plate, () -> {
            Trip trip = activeTrip(plate);
            if (trip == null || trip.stage != TripStage.DEPARTING) {
                return;
            }
            trip.stage = TripStage.PAYMENT;
            trip.stageStartedAt = clock.now();
            SettlementResult settlement = payAndExit(trip.sessionId, gate, "CARD");
            if (!settlement.gateAllowed()) {
                trip.stage = TripStage.PAYMENT;
            }
        });
    }

    /** Runs events whose simulated deadlines have passed and creates due arrivals. 中文：处理到期事件和新到达车辆。 */
    private synchronized void tickSafely() {
        try {
            processDueEvents();
        } catch (RuntimeException ignored) {
            // Keep the demo scheduler alive; the next tick can continue with later events.
            LOGGER.log(Level.WARNING, "Scenario tick failed; later events will continue", ignored);
        }
    }

    /** Executes queued events in simulated-time order. 中文：按模拟时间顺序执行到期事件。 */
    private void processDueEvents() {
        Instant target = clock.now();
        while (true) {
            Event event = events.peek();
            boolean arrivalDue = running && !nextArrival.isAfter(target);
            boolean eventDue = event != null && !event.at().isAfter(target);
            if (!arrivalDue && !eventDue) break;
            if (arrivalDue && (!eventDue || nextArrival.isBefore(event.at()))) {
                Instant at = nextArrival;
                nextArrival = nextArrival.plusSeconds(settings.arrivalIntervalSeconds());
                clock.atTime(at, () -> {
                    service.checkTimeouts();
                    if (activePlates.size() < settings.maxConcurrentVehicles()) createTrip();
                });
            } else {
                events.remove();
                clock.atTime(event.at(), () -> {
                    service.checkTimeouts();
                    event.action().run();
                    service.checkTimeouts();
                });
            }
        }
        service.checkTimeouts();
    }

    /** Orders equal-time events and associates them with their vehicle. 中文：给同刻事件稳定排序，并关联车辆以便取消。 */
    private void schedule(Instant at, String plate, Runnable action) {
        events.add(new Event(at, eventOrder++, plate, action));
    }

    /** Alerts while the delayed vehicle is still travelling. 中文：在延迟车辆仍行驶时及时发布告警。 */
    private void scheduleDrivingAlert(String plate, String space, int expectedMinutes, boolean entry) {
        schedule(clock.now().plus(Duration.ofMinutes(expectedMinutes)).plusNanos(1), plate, () -> {
            Trip trip = activeTrip(plate);
            if (trip != null && trip.stage == (entry ? TripStage.ASSIGNED : TripStage.DEPARTING)) {
                service.reportPatrolFinding(new PatrolReport(space, plate, Incident.Type.DRIVING_TIMEOUT,
                        entry ? "DRIVING_TIMEOUT_ENTRY" : "DRIVING_TIMEOUT_EXIT", clock.now()));
            }
        });
    }

    /** Returns the immutable runtime layout. 中文：读取当前不可变的演示布局。 */
    public AirportLayout layout() { return layout; }

    /** Finds a free space other than the assignment for the misparking scenario. 中文：为错停场景寻找另一个空闲车位。 */
    private String alternateFreeSpace(String assigned) {
        return service.getSpaces(null).stream()
                .filter(space -> !space.id().equals(assigned) && space.enabled()
                        && space.status() == ParkingSpaceStatus.FREE)
                .map(ParkingSpace::id).findFirst().orElse(assigned);
    }

    /** Selects a configured zone in proportion to its weight. 中文：按实际分区的权重抽取目标区。 */
    private String choosePreferredZone(SimulationSettings selected) {
        List<String> zones = layout.zones().stream().map(AirportLayout.Zone::id).toList();
        int total = zones.stream().mapToInt(id -> selected.zoneWeights().getOrDefault(id, 0)).sum();
        if (total == 0) return zones.get(random.nextInt(zones.size()));
        int pick = random.nextInt(total);
        for (String zone : zones) {
            pick -= selected.zoneWeights().getOrDefault(zone, 0);
            if (pick < 0) return zone;
        }
        return zones.getLast();
    }

    /** Finds an accessible free space different from the assigned space. 中文：寻找另一个可复现的无障碍目标车位。 */
    private String alternateAccessibleSpace(String assigned) {
        return service.getSpaces(null).stream()
                .filter(space -> !space.id().equals(assigned) && space.enabled() && space.accessible()
                        && space.status() == ParkingSpaceStatus.FREE)
                .map(ParkingSpace::id).findFirst().orElse(assigned);
    }

    /** Stops the scheduler and freezes the clock. 中文：关闭后台调度并暂停模拟时间。 */
    @Override
    public synchronized void close() {
        pause();
        executor.shutdownNow();
    }
}

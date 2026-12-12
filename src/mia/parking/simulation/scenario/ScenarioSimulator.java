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

    /** Explains a blocked physical arrival instead of silently freezing a driving icon.
     * 中文：说明真实入位受阻原因，避免行驶图标无提示地停住。
     */
    public enum TravelWaitReason { NONE, DEVICE_OFFLINE, SPACE_UNAVAILABLE, EXIT_UNAVAILABLE, PAYMENT_FAILED }

    /** Immutable live-session data for the vehicle console. 中文：车辆控制台使用的只读会话快照。 */
    public record VehicleTrip(String sessionId, String plate, UserCategory userCategory,
                              String flightNumber, String terminalId, String airline,
                              String assignedSpaceId, String actualSpaceId, String preferredZoneId,
                              int entryTravelMinutes, int exitTravelMinutes,
                              TripStage stage, Instant enteredAt, String entryGateId, String exitGateId,
                              Instant stageStartedAt, Instant movementEndsAt, TravelWaitReason waitReason) {
        /** Preserves existing view/test callers without a scheduled movement deadline.
         * 中文：兼容尚未提供计划行驶终点时间的界面和检查调用。
         */
        public VehicleTrip(String sessionId, String plate, UserCategory userCategory,
                           String flightNumber, String terminalId, String airline,
                           String assignedSpaceId, String actualSpaceId, String preferredZoneId,
                           int entryTravelMinutes, int exitTravelMinutes, TripStage stage,
                           Instant enteredAt, String entryGateId, String exitGateId, Instant stageStartedAt) {
            this(sessionId,plate,userCategory,flightNumber,terminalId,airline,assignedSpaceId,actualSpaceId,
                    preferredZoneId,entryTravelMinutes,exitTravelMinutes,stage,enteredAt,entryGateId,exitGateId,
                    stageStartedAt,null,TravelWaitReason.NONE);
        }
    }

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
        private Instant movementEndsAt;
        private TravelWaitReason waitReason = TravelWaitReason.NONE;
        private long movementVersion;
        private Runnable movementAction;
        private SimulationSettings automaticSettings;
        private boolean inject, exitDrivingTimeout, recovered;
        private Instant departureDue;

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
                    entry.entryGateId(), exitGateId, stageStartedAt, movementEndsAt, waitReason);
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
        settings = new SimulationSettings(100, 48, 30, 3, 4, weights, 10, SimulationSettings.Anomaly.MISPARK);
        if (!layout.terminals().isEmpty()) demoFlight = new DemoFlight("DEMO208", layout.terminals().getFirst().id(), layout.name());
        executor.scheduleAtFixedRate(this::tickSafely, 150, 150, TimeUnit.MILLISECONDS);
    }

    /** Starts automated arrivals at the selected simulated-time rate. 中文：按当前设置启动自动车辆流。 */
    public synchronized void start() {
        if (running && !singleScenario) return;
        singleScenario = false;
        running = true;
        resumeMovements();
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
        resumeMovements();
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
        resumeMovements();
        return true;
    }

    /** Adds a normal vehicle without changing simulation controls. 中文：追加正常车辆并保留仿真运行状态及参数。 */
    public synchronized EntryResult simulateEntry() {
        SimulationSettings current = settings;
        return createTrip(new SimulationSettings(current.maxConcurrentVehicles(), current.arrivalIntervalSeconds(),
                current.parkingDurationMinutes(), current.travelDurationMinutes(), current.timeMultiplier(),
                current.zoneWeights(), 0, SimulationSettings.Anomaly.NONE));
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

    /** Rebuilds normal automatic flows, leaving all physical actions paused until resumed.
     * 中文：恢复正常自动流程，启动前不执行物理事件或支付。
     */
    public synchronized void restoreActiveTrips() {
        for (ParkingSession session : service.getActiveSessions()) {
            if (tripsBySession.containsKey(session.id())) continue;
            EntryResult assignment = new EntryResult(true, session.id(), session.assignedSpaceId(), null, "Restored");
            Trip trip = new Trip(session.entry(), assignment, session.entry().preferredZoneId(), session.enteredAt());
            trip.entryTravelMinutes = layout.travelMinutes(session.entry().entryGateId(), session.assignedSpaceId(), settings.travelDurationMinutes());
            trip.actualSpaceId = session.actualSpaceId();
            trip.recovered = true;
            trip.automaticSettings = new SimulationSettings(settings.maxConcurrentVehicles(), settings.arrivalIntervalSeconds(),
                    settings.parkingDurationMinutes(), settings.travelDurationMinutes(), settings.timeMultiplier(),
                    settings.zoneWeights(), 0, SimulationSettings.Anomaly.NONE);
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
                if (trip.exitGateId != null) trip.exitTravelMinutes = layout.travelMinutes(trip.exitGateId, trip.actualSpaceId, settings.travelDurationMinutes());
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
        EntryResult result = registerVehicle(request, request == null ? null : request.preferredZoneId());
        if (result.accepted() && running) resumeMovement(tripsBySession.get(result.sessionId()));
        return result;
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
        return arrive(trip.entry.plate(), trip.assignedSpaceId, trip.assignedSpaceId,
                trip.inject, trip.exitDrivingTimeout, trip.automaticSettings);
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
        cancelMovement(trip);
        trip.stage = TripStage.DEPARTING;
        trip.stageStartedAt = clock.now();
        var exits = layout.gatesFor(trip.actualSpaceId, false);
        if (!exits.isEmpty()) {
            trip.exitGateId = exits.getFirst().id();
            trip.exitTravelMinutes = layout.travelMinutes(trip.exitGateId, trip.actualSpaceId, settings.travelDurationMinutes());
        }
        if (trip.automaticSettings != null) scheduleExit(trip.entry.plate(), false, trip.actualSpaceId, trip.automaticSettings);
        else if (running) resumeMovement(trip);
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
        cancelMovement(trip);
        SpaceEvent departure = devices.detectDeparture(trip.actualSpaceId, trip.entry.plate());
        if (departure == null) return false;
        service.handleSpaceEvent(departure);
        SpaceEvent arrival = devices.detectArrival(trip.assignedSpaceId, trip.entry.plate());
        if (arrival == null) {
            trip.stage = TripStage.ASSIGNED;
            trip.stageStartedAt = clock.now();
            if (running) resumeMovement(trip);
            return false;
        }
        service.handleSpaceEvent(arrival);
        trip.actualSpaceId = trip.assignedSpaceId;
        trip.stageStartedAt = clock.now();
        if (trip.automaticSettings != null) scheduleAutomaticDeparture(trip);
        return true;
    }

    /** Marks arrival at an exit gate. 中文：将车辆推进到出口待结算阶段。 */
    public synchronized boolean arriveAtExit(String sessionId) {
        Trip trip = tripsBySession.get(sessionId);
        if (trip == null || trip.stage != TripStage.DEPARTING) {
            return false;
        }
        cancelMovement(trip);
        trip.stage = TripStage.PAYMENT;
        trip.stageStartedAt = clock.now();
        if (trip.automaticSettings != null)
            queueMovement(trip, clock.now(), () -> attemptAutomaticPayment(trip));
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
        // Core owns payment capture for both the vehicle and settlement pages.
        if (request == null) {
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
        cancelMovement(trip);
        tripsBySession.remove(trip.sessionId);
        activePlates.remove(trip.entry.plate());
    }

    private Trip activeTrip(String plate) {
        return tripsBySession.values().stream().filter(trip -> trip.entry.plate().equals(plate))
                .findFirst().orElse(null);
    }

    /** Creates one entry and schedules its later device events. 中文：提交一次入场采集并安排后续设备事件。 */
    private void createTrip() {
        createTrip(settings);
    }

    /** Creates and reports one trip with captured settings. 中文：使用独立参数创建车辆并返回入场结果。 */
    private EntryResult createTrip(SimulationSettings tripSettings) {
        if (activePlates.size() >= settings.maxConcurrentVehicles())
            return rejectedEntry("The configured concurrent vehicle limit has been reached.");
        String plate = layout.id() + "-" + sequence.incrementAndGet();
        var entries = layout.gates().stream().filter(AirportLayout.Gate::entryAllowed)
                .filter(g -> devices.isDeviceOnline("BAR-" + g.id())).toList();
        if (entries.isEmpty()) return rejectedEntry("The selected entry gate or terminal is offline.");
        if (layout.zones().isEmpty()) return rejectedEntry("No qualified space is available; try another area or wait.");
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
        if (!result.accepted()) return result;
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
            trip.automaticSettings = tripSettings;
            trip.inject = inject;
            trip.exitDrivingTimeout = exitDrivingTimeout;
        }
        int travelMinutes = expectedTravelMinutes * (drivingTimeout ? 2 : 1);
        Instant arrivalAt = clock.now().plus(Duration.ofMinutes(travelMinutes));
        if (drivingTimeout) scheduleDrivingAlert(plate, assigned, expectedTravelMinutes, true);
        queueMovement(trip, arrivalAt, () -> arrive(plate, assigned, actualSpace, inject,
                exitDrivingTimeout, tripSettings));
        return result;
    }

    /** Confirms parking and schedules departure, timeout, or device-failure follow-up. 中文：处理入位事件并安排停车后的流程。 */
    private boolean arrive(String plate, String assigned, String actual, boolean inject,
                        boolean exitDrivingTimeout, SimulationSettings tripSettings) {
        Trip trip = activeTrip(plate);
        if (trip == null || trip.stage != TripStage.ASSIGNED) {
            return false;
        }
        ParkingSpace target = service.getSpaceDetails(actual).orElse(null);
        if (target != null && !actual.equals(assigned) && target.status() != ParkingSpaceStatus.FREE && tripSettings != null) {
            actual = tripSettings.anomaly() == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION
                    ? alternateAccessibleSpace(assigned) : alternateFreeSpace(assigned);
        }
        target = service.getSpaceDetails(actual).orElse(null);
        if (!devices.isDeviceOnline("CAM-" + actual) || !devices.isDeviceOnline("SNR-" + actual)) {
            trip.waitReason = TravelWaitReason.DEVICE_OFFLINE;
            return false;
        }
        if (target == null || !target.enabled()
                || target.status() != ParkingSpaceStatus.FREE && !(target.status() == ParkingSpaceStatus.RESERVED
                    && plate.equalsIgnoreCase(target.assignedPlate()))) {
            trip.waitReason = TravelWaitReason.SPACE_UNAVAILABLE;
            return false;
        }
        final String parkedSpace = actual;
        SpaceEvent event = devices.detectArrival(actual, plate);
        if (event == null) {
            trip.waitReason = TravelWaitReason.SPACE_UNAVAILABLE;
            return false;
        }
        service.handleSpaceEvent(event);
        boolean confirmed = service.getActiveSessions().stream().anyMatch(session -> session.id().equals(trip.sessionId)
                && parkedSpace.equals(session.actualSpaceId()) && session.leftSpaceAt() == null && session.parkedAt() != null);
        if (!confirmed) { trip.waitReason = TravelWaitReason.SPACE_UNAVAILABLE; return false; }
        cancelMovement(trip);
        trip.actualSpaceId = actual;
        trip.stage = TripStage.PARKED;
        trip.stageStartedAt = clock.now();
        if (tripSettings == null) return true;
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.ACCESSIBLE_SPACE_VIOLATION
                && service.getSpaceDetails(actual).orElseThrow().accessible()) {
            service.reportPatrolFinding(new PatrolReport(actual, plate, Incident.Type.ACCESSIBLE_SPACE_VIOLATION,
                    "Vehicle occupied an accessible space without an accessibility requirement.", clock.now()));
        }
        Instant leaveAt = trip.departureDue == null
                ? clock.now().plus(Duration.ofMinutes(tripSettings.parkingDurationMinutes())) : trip.departureDue;
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.OVERSTAY) {
            int declaredMinutes = Math.max(1, tripSettings.parkingDurationMinutes() / 2);
            Instant alertAt = clock.now().plus(Duration.ofMinutes(declaredMinutes));
            schedule(alertAt.plusNanos(1), plate, service::checkTimeouts);
            leaveAt = clock.now().plus(Duration.ofMinutes(tripSettings.parkingDurationMinutes() + 2L));
        }
        if (inject && tripSettings.anomaly() == SimulationSettings.Anomaly.DEVICE_FAILURE) {
            Instant failureAt = clock.now().plus(Duration.ofMinutes(1));
            queueMovement(trip, failureAt, () -> failAndExit(plate, parkedSpace, tripSettings));
        } else {
            trip.departureDue = leaveAt;
            scheduleAutomaticDeparture(trip);
        }
        return true;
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
        cancelMovement(trip);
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
        if (event == null) {
            TravelWaitReason reason = !devices.isDeviceOnline("CAM-" + spaceId) || !devices.isDeviceOnline("SNR-" + spaceId)
                    ? TravelWaitReason.DEVICE_OFFLINE : TravelWaitReason.SPACE_UNAVAILABLE;
            waitForRetry(trip, reason, () -> depart(plate, spaceId, drivingTimeout, tripSettings));
            return;
        }
        service.handleSpaceEvent(event);
        cancelMovement(trip);
        trip.stage = TripStage.DEPARTING;
        trip.stageStartedAt = clock.now();
        scheduleExit(plate, drivingTimeout, spaceId, tripSettings);
    }

    /** Captures digital payment and completes the exit request. 中文：采集数字支付并完成出场请求。 */
    private void scheduleExit(String plate, boolean drivingTimeout, String spaceId, SimulationSettings tripSettings) {
        var exits = layout.gatesFor(spaceId, false);
        Trip trip = activeTrip(plate);
        if (trip == null) return;
        if (exits.isEmpty()) {
            waitForRetry(trip, TravelWaitReason.EXIT_UNAVAILABLE, () -> scheduleExit(plate, drivingTimeout, spaceId, tripSettings));
            return;
        }
        String gate = exits.get(random.nextInt(exits.size())).id();
        int expectedTravelMinutes = layout.travelMinutes(
                gate, spaceId, tripSettings.travelDurationMinutes());
        int travelMinutes = expectedTravelMinutes * (drivingTimeout ? 2 : 1);
        trip.exitTravelMinutes = expectedTravelMinutes;
        trip.exitGateId = gate;
        if (drivingTimeout) scheduleDrivingAlert(plate, spaceId, expectedTravelMinutes, false);
        queueMovement(trip, clock.now().plus(Duration.ofMinutes(travelMinutes)), () -> arriveAtExit(trip.sessionId));
    }

    /** Rebuilds a single departure deadline from real accumulated parking time.
     * 中文：根据实际累计停车时间重建唯一离位截止任务。
     */
    private void scheduleAutomaticDeparture(Trip trip) {
        Instant now = clock.now();
        if (trip.recovered) {
            ParkingSession session = service.getActiveSessions().stream()
                    .filter(item -> item.id().equals(trip.sessionId)).findFirst().orElse(null);
            if (session == null) { forgetTrip(trip); return; }
            Duration allowed = session.entry().expectedDuration() == null ? Duration.ofMinutes(1439) : session.entry().expectedDuration();
            if (session.entry().userCategory() == UserCategory.PROFESSIONAL_TRANSPORT && allowed.compareTo(Duration.ofHours(24)) > 0)
                allowed = Duration.ofHours(24);
            Duration remaining = allowed.minus(session.parkingDurationUntil(now));
            trip.departureDue = remaining.isNegative() ? now : now.plus(remaining);
        } else if (trip.departureDue == null) {
            trip.departureDue = now.plus(Duration.ofMinutes(trip.automaticSettings.parkingDurationMinutes()));
        }
        Instant due = trip.departureDue.isBefore(now) ? now : trip.departureDue;
        queueMovement(trip, due, () -> depart(trip.entry.plate(), trip.actualSpaceId, trip.exitDrivingTimeout, trip.automaticSettings));
    }

    /** Retains blocked work for one attempt per scheduler cycle, without a same-time event loop.
     * 中文：保留受阻任务，每个调度周期只重试一次，避免同一时刻无限循环。
     */
    private void waitForRetry(Trip trip, TravelWaitReason reason, Runnable action) {
        cancelMovement(trip);
        long version = trip.movementVersion;
        TripStage stage = trip.stage;
        trip.waitReason = reason;
        trip.movementAction = () -> {
            if (tripsBySession.get(trip.sessionId) == trip && trip.movementVersion == version && trip.stage == stage) action.run();
        };
    }

    /** Retries failed automatic settlement; a successful exit removes every remaining callback.
     * 中文：自动结算失败时保留重试，出场成功后清除所有回调。
     */
    private void attemptAutomaticPayment(Trip trip) {
        if (trip.exitGateId == null) {
            var exits = layout.gatesFor(trip.actualSpaceId, false);
            if (!exits.isEmpty()) trip.exitGateId = exits.getFirst().id();
        }
        if (trip.exitGateId == null) {
            waitForRetry(trip, TravelWaitReason.EXIT_UNAVAILABLE, () -> attemptAutomaticPayment(trip));
            return;
        }
        SettlementResult result = payAndExit(trip.sessionId, trip.exitGateId, "CARD");
        if (!result.gateAllowed()) {
            String gate = trip.exitGateId;
            TravelWaitReason reason = !devices.isDeviceOnline("BAR-" + gate) || !devices.isDeviceOnline("CAM-GATE-" + gate)
                    ? TravelWaitReason.EXIT_UNAVAILABLE : TravelWaitReason.PAYMENT_FAILED;
            waitForRetry(trip, reason, () -> attemptAutomaticPayment(trip));
        }
    }

    /** Runs events whose simulated deadlines have passed and creates due arrivals. 中文：处理到期事件和新到达车辆。 */
    private synchronized void tickSafely() {
        try {
            if (running) processDueEvents();
        } catch (RuntimeException ignored) {
            // Keep the demo scheduler alive; the next tick can continue with later events.
            LOGGER.log(Level.WARNING, "Scenario tick failed; later events will continue", ignored);
        }
    }

    /** Executes queued events in simulated-time order. 中文：按模拟时间顺序执行到期事件。 */
    private void processDueEvents() {
        // Retry blocked stage actions once at the current time, never backdate a successful retry.
        // 中文：受阻阶段任务每个调度周期只重试一次，成功重试使用当前时间而非过去的截止时间。
        for (Trip trip : List.copyOf(tripsBySession.values()))
            if (trip.waitReason != TravelWaitReason.NONE && trip.movementAction != null) trip.movementAction.run();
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

    /** Attaches missing travel events without replacing an existing automatic/anomaly schedule.
     * 中文：补齐缺失的行驶事件，不覆盖已有自动流程或异常演练的时刻。
     */
    private void resumeMovements() {
        for (Trip trip : List.copyOf(tripsBySession.values())) resumeMovement(trip);
    }

    /** Resumes one missing stage task, preserving existing deadlines and blocked retries.
     * 中文：补齐缺失阶段任务，保留已有截止时间及受阻重试。
     */
    private void resumeMovement(Trip trip) {
        if (trip.movementAction != null) return;
        if (trip.automaticSettings != null && trip.stage == TripStage.PARKED) {
            scheduleAutomaticDeparture(trip);
            return;
        }
        if (trip.automaticSettings != null && trip.stage == TripStage.PAYMENT) {
            queueMovement(trip, clock.now(), () -> attemptAutomaticPayment(trip));
            return;
        }
        if (trip.automaticSettings != null && trip.stage == TripStage.DEPARTING && trip.exitGateId == null) {
            scheduleExit(trip.entry.plate(), false, trip.actualSpaceId, trip.automaticSettings);
            return;
        }
        if (trip.movementEndsAt != null || trip.stage != TripStage.ASSIGNED && trip.stage != TripStage.DEPARTING) return;
        boolean entry = trip.stage == TripStage.ASSIGNED;
        int minutes = entry ? trip.entryTravelMinutes : trip.exitTravelMinutes;
        if (!entry && trip.exitGateId == null) return;
        Instant due = trip.stageStartedAt.plus(Duration.ofMinutes(Math.max(1, minutes)));
        if (due.isBefore(clock.now())) due = clock.now();
        queueMovement(trip, due, entry
                ? () -> arrive(trip.entry.plate(), trip.assignedSpaceId, trip.assignedSpaceId,
                        trip.inject, trip.exitDrivingTimeout, trip.automaticSettings)
                : () -> arriveAtExit(trip.sessionId));
    }

    /** Owns one versioned movement event; manual advancement invalidates its callback and retries.
     * 中文：以版本号管理唯一行驶事件，手动推进会使旧回调及其重试失效。
     */
    private void queueMovement(Trip trip, Instant due, Runnable action) {
        if (trip == null) return;
        long version = ++trip.movementVersion;
        TripStage stage = trip.stage;
        trip.movementEndsAt = due;
        trip.movementAction = () -> {
            if (tripsBySession.get(trip.sessionId) == trip && trip.movementVersion == version && trip.stage == stage) action.run();
        };
        schedule(due, trip.entry.plate(), trip.movementAction);
    }

    /** Cancels previous-stage events when a real device/manual transition succeeds.
     * 中文：真实设备或手动阶段转换成功后取消上一阶段事件。
     */
    private void cancelMovement(Trip trip) {
        events.removeIf(event -> event.plate().equalsIgnoreCase(trip.entry.plate()));
        trip.movementVersion++;
        trip.movementAction = null;
        trip.movementEndsAt = null;
        trip.waitReason = TravelWaitReason.NONE;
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

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.app;

import java.nio.file.Path;
import java.time.Duration;
import mia.parking.core.DefaultParkingControlService;
import mia.parking.core.port.DeviceSpaceStatus;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.FlightInfo;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.persistence.JdbcParkingRepository;
import mia.parking.infrastructure.persistence.SiteLayoutImporter;
import mia.parking.core.port.ParkingRepository;
import mia.parking.core.domain.ParkingSpaceStatus;
import mia.parking.infrastructure.recovery.CacheBackupTask;
import mia.parking.infrastructure.recovery.FileSnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Shared composition for the native app and reproducible real-JVM crash checks.
 * 中文：原生应用和可复现 JVM 崩溃验收共用的装配入口。
 */
public final class ParkingRuntime implements AutoCloseable {
    private final DefaultParkingControlService service;
    private final SimulatedDeviceGateway devices;
    private final ScenarioSimulator simulator;
    private final CacheBackupTask backups;
    private final AirportLayout layout;

    /** Loads this airport's checkpoint or initializes a fresh in-memory demonstration.
     * 中文：读取本机场检查点，或初始化新的内存联调现场。
     */
    public ParkingRuntime(AirportLayout requested, Path directory, boolean restore, SimulationClock clock) {
        this(requested, directory, restore, clock, null);
    }

    public ParkingRuntime(AirportLayout requested, Path directory, boolean restore, SimulationClock clock,
                          JdbcParkingRepository database) {
        String prefix = database == null ? "" : "mysql-";
        String filename = prefix + requested.id().replaceAll("[^A-Za-z0-9_-]", "_") + ".snapshot";
        FileSnapshotStore store = new FileSnapshotStore(directory.resolve(filename));
        var saved = restore ? store.load() : java.util.Optional.<mia.parking.core.domain.ParkingStateSnapshot>empty();
        if (saved.isPresent() && saved.get().airportLayout() != null
                && !requested.id().equals(saved.get().airportLayout().id()))
            throw new IllegalStateException("Checkpoint airport ID does not match the selected airport.");
        layout = database == null && saved.isPresent() && saved.get().airportLayout() != null
                ? saved.get().airportLayout() : requested;
        if (saved.isPresent()) clock.restore(saved.get().savedAt());
        ParkingRepository repository;
        if (database == null) {
            InMemoryParkingRepository memory = new InMemoryParkingRepository(layout, clock);
            repository = memory;
            if (!layout.terminals().isEmpty()) {
                String terminal = layout.terminals().getFirst().id();
                memory.putFlight(new FlightInfo("DEMO208", terminal, layout.name(), clock.now().plus(Duration.ofHours(1)), FlightInfo.Direction.DEPARTURE));
                memory.putFlight(new FlightInfo("DEMO-LATE", terminal, layout.name(), clock.now().plus(Duration.ofHours(6)), FlightInfo.Direction.DEPARTURE));
                memory.putFlight(new FlightInfo("DEMO-ARR", terminal, layout.name(), clock.now().plus(Duration.ofMinutes(30)), FlightInfo.Direction.ARRIVAL));
            }
        } else {
            repository = database;
            database.lastActivity().filter(at -> at.isAfter(clock.now())).ifPresent(clock::restore);
        }
        devices = new SimulatedDeviceGateway();
        devices.configure(layout, clock);
        // The simulator has no external hardware process; rehydrate its saved physical reports first.
        // 中文：模拟器没有独立的现场硬件进程，先恢复已保存的物理报告，再由核心重新查询核对。
        if (database == null) {
            saved.ifPresent(checkpoint -> devices.restoreState(checkpoint.deviceStatuses().stream()
                    .map(s -> new DeviceSpaceStatus(s.spaceId(), s.enabled(), s.occupied(), s.plate())).toList(), checkpoint.devices()));
        } else {
            var occupants = database.loadActiveSessions().stream()
                    .filter(s -> s.actualSpaceId() != null && s.leftSpaceAt() == null)
                    .collect(java.util.stream.Collectors.toMap(s -> s.actualSpaceId(), s -> s.entry().plate()));
            var reports = database.loadSpaces().stream().map(space -> {
                String plate = occupants.get(space.id());
                if (plate == null && space.status() == ParkingSpaceStatus.MISPARKED) {
                    plate = space.assignedPlate();
                }
                return new DeviceSpaceStatus(space.id(), space.enabled(), plate != null, plate);
            }).toList();
            devices.restoreState(reports, saved.map(s -> s.devices()).orElseGet(java.util.List::of));
        }
        var tariff = database == null
                ? SiteLayoutImporter.offlineTariff(ParkingApplication.applicationDirectory().resolve("files")
                        .resolve(layout.id().equals("REG-02") ? "regional.xml" : "mia.xml"),
                        (InMemoryParkingRepository) repository)
                : database.loadTariff();
        service = new DefaultParkingControlService(repository, store, clock, devices, tariff);
        if (database == null && saved.isPresent()) service.restoreSnapshot();
        service.saveSnapshot();
        simulator = new ScenarioSimulator(service, devices, clock, layout);
        simulator.restoreActiveTrips();
        backups = new CacheBackupTask(service, Duration.ofSeconds(5));
    }

    /** Returns the core coordinator. 中文：返回核心协调服务。 */
    public DefaultParkingControlService service() { return service; }
    /** Returns the replaceable simulated hardware adapter. 中文：返回可替换的模拟硬件适配器。 */
    public SimulatedDeviceGateway devices() { return devices; }
    /** Returns the event simulator connected to the restored visits. 中文：返回接好恢复会话的事件模拟器。 */
    public ScenarioSimulator simulator() { return simulator; }
    /** Returns the selected or restored layout. 中文：返回选定或已恢复的布局。 */
    public AirportLayout layout() { return layout; }

    /** Stops producers before writing a final consistent checkpoint.
     * 中文：先停止事件产生者，再保存最终一致的检查点。
     */
    @Override public void close() {
        backups.close(); simulator.close(); service.saveSnapshot();
    }
}

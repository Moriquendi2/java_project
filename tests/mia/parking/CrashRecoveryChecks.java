/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import mia.parking.app.ParkingRuntime;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.recovery.FileSnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.scenario.*;

/** Kills a real writer JVM and verifies the native application's runtime in a second JVM.
 * 中文：强制终止真实写入 JVM，并在第二个 JVM 验证原生应用使用的同一运行上下文。
 */
public final class CrashRecoveryChecks {
    /** Prevents utility construction. 中文：禁止实例化检查入口。 */
    private CrashRecoveryChecks() { }

    /** Runs parent acceptance or one isolated worker process. 中文：执行父进程验收或独立子进程工作。 */
    public static void main(String[] args) throws Exception {
        if (args.length == 3) {
            if (args[0].equals("write")) write(Path.of(args[1]), airport(args[2]));
            else read(Path.of(args[1]), airport(args[2]));
            return;
        }
        for (String airport : List.of("mia", "regional")) verifyProcess(airport);
        System.out.println("PASS: forced JVM termination and restart for MIA and regional; six visit stages recovered and completed in each.");
    }

    /** Waits for the automatic checkpoint, kills only the worker it created, then restarts it.
     * 中文：等待自动检查点后，只强制终止自己创建的工作进程，再启动恢复进程。
     */
    private static void verifyProcess(String airport) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("out", "checks").toAbsolutePath(), "crash-" + airport + "-");
        Path writerLog = directory.resolve("writer.log");
        Process writer = start("write", directory, airport, writerLog);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (!Files.exists(directory.resolve("ready")) && writer.isAlive() && System.nanoTime() < deadline) Thread.sleep(50);
            require(Files.exists(directory.resolve("ready")), "Writer did not checkpoint: " + Files.readString(writerLog));
            writer.destroyForcibly();
            require(writer.waitFor(5, TimeUnit.SECONDS), "Writer did not terminate");
        } finally { if (writer.isAlive()) writer.destroyForcibly(); }
        Path readerLog = directory.resolve("reader.log");
        Process reader = start("read", directory, airport, readerLog);
        try {
            require(reader.waitFor(20, TimeUnit.SECONDS), "Reader did not finish");
            require(reader.exitValue() == 0, "Recovery failed: " + Files.readString(readerLog));
            System.out.println(airport + ": " + Files.readString(readerLog).trim());
        } finally { if (reader.isAlive()) reader.destroyForcibly(); }
    }

    /** Starts a child with the exact compiled acceptance classpath. 中文：使用验收编译结果的完整类路径启动子进程。 */
    private static Process start(String mode, Path directory, String airport, Path log) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
        return new ProcessBuilder(java, "-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8", "-cp", System.getProperty("java.class.path"),
                CrashRecoveryChecks.class.getName(), mode, directory.toString(), airport)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    /** Creates six unfinished phases, then relies on the same five-second task used by Swing.
     * 中文：建立六种未结束阶段，并依靠 Swing 使用的同一五秒任务自动备份。
     */
    private static void write(Path directory, AirportLayout layout) throws Exception {
        SimulationClock clock = new SimulationClock(Instant.parse("2026-12-08T00:00:00Z"));
        ParkingRuntime runtime = new ParkingRuntime(layout, directory, true, clock);
        clock.advance(Duration.ofDays(10));
        for (String plate : List.of("WAIT", "PARK", "EXIT", "FAULT", "WRONG", "RELOCATING")) {
            String gate = layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id();
            EntryResult entry = runtime.simulator().registerVehicle(new EntryRequest(plate, "CAR", UserCategory.OCCASIONAL,
                    null, gate, "DEMO", layout.terminals().getFirst().id(), null, Duration.ofHours(1), false, false));
            require(entry.accepted(), "Entry rejected for " + plate);
            if (plate.equals("WAIT")) continue;
            if (plate.equals("WRONG") || plate.equals("RELOCATING")) {
                ParkingSpace other = runtime.service().getSpaces(null).stream().filter(s -> s.enabled()
                        && s.status() == ParkingSpaceStatus.FREE && !s.id().equals(entry.assignedSpaceId())).findFirst().orElseThrow();
                runtime.service().handleSpaceEvent(runtime.devices().detectArrival(other.id(), plate));
                if (plate.equals("RELOCATING")) {
                    require(runtime.service().requestParkingCorrection(entry.sessionId()).accepted(), "Correction reservation");
                    runtime.service().handleSpaceEvent(runtime.devices().detectDeparture(other.id(), plate));
                }
            } else {
                require(runtime.simulator().confirmArrival(entry.sessionId()), "Arrival for " + plate);
                if (plate.equals("EXIT")) require(runtime.simulator().departVehicle(entry.sessionId()), "Departure");
                if (plate.equals("FAULT")) runtime.service().handleSpaceEvent(runtime.devices()
                        .failDevice(entry.assignedSpaceId(), "SNR-" + entry.assignedSpaceId(), plate));
            }
        }
        Path file = directory.resolve(layout.id() + ".snapshot");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        // Observe the completed-save signal before opening the file. Repeated independent reads
        // can deny Windows atomic replacement while the real backup writer holds another lock.
        // 中文：先观察保存完成标志再读文件，避免测试反复打开文件阻止 Windows 原子替换。
        while (!clock.now().equals(runtime.service().getRecoveryStatus().lastSavedAt()) && System.nanoTime() < deadline)
            Thread.sleep(50);
        require(clock.now().equals(runtime.service().getRecoveryStatus().lastSavedAt()), "Automatic checkpoint was not completed");
        ParkingStateSnapshot saved = new FileSnapshotStore(file).load().orElseThrow();
        require(saved.sessions().size() == 6 && saved.sessions().equals(runtime.service().getActiveSessions())
                && saved.spaces().equals(runtime.service().getSpaces(null)), "Automatic checkpoint must contain exact six-session state");
        Files.copy(file, directory.resolve("expected.snapshot"));
        Files.writeString(directory.resolve("ready"), "automatic five-second checkpoint complete");
        // The parent forcibly terminates this JVM. No close(), shutdown hook or final manual save runs.
        // 中文：父进程将强制终止此 JVM，不执行 close、关闭钩子或最终手动保存。
        Thread.sleep(TimeUnit.MINUTES.toMillis(5));
    }

    /** Restores exact cache values and advances all recovered visits through the real C adapter.
     * 中文：恢复精确缓存值，并通过实际 C 适配器让所有恢复会话继续完成。
     */
    private static void read(Path directory, AirportLayout requested) throws Exception {
        ParkingStateSnapshot expected = new FileSnapshotStore(directory.resolve("expected.snapshot")).load().orElseThrow();
        SimulationClock clock = new SimulationClock();
        try (ParkingRuntime runtime = new ParkingRuntime(requested, directory, true, clock)) {
            require(clock.now().equals(expected.savedAt()) && clock.rate() == 0, "Accelerated time not restored/paused");
            require(runtime.service().getActiveSessions().equals(expected.sessions()), "Session identity, stages or timestamps changed");
            require(runtime.service().getSpaces(null).equals(expected.spaces()), "Space cache changed during recovery");
            require(runtime.service().getRecoveryStatus().restoredSessions() == 6, "Recovery count");
            require(!runtime.simulator().isRunning() && runtime.simulator().activeTrips().size() == 6, "Recovered manual controls");
            require(runtime.devices().queryDevices().stream().anyMatch(d -> !d.online()), "Failed sensor health lost");
            require(runtime.devices().queryDevices().stream().noneMatch(d -> d.open()), "Restored barrier must start closed");
            for (var trip : List.copyOf(runtime.simulator().activeTrips())) {
                if (trip.plate().equals("FAULT")) {
                    runtime.devices().restartDevice("SNR-" + trip.actualSpaceId());
                    runtime.service().setSpaceEnabled(trip.actualSpaceId(), true);
                }
                if (trip.plate().equals("WRONG")) require(runtime.simulator().correctMisparking(trip.sessionId()), "Recovered correction");
                var current = runtime.simulator().activeTrips().stream().filter(t -> t.sessionId().equals(trip.sessionId())).findFirst().orElseThrow();
                if (current.stage() == ScenarioSimulator.TripStage.ASSIGNED) require(runtime.simulator().confirmArrival(current.sessionId()), "Recovered pending arrival");
                current = runtime.simulator().activeTrips().stream().filter(t -> t.sessionId().equals(trip.sessionId())).findFirst().orElseThrow();
                if (current.stage() == ScenarioSimulator.TripStage.PARKED) require(runtime.simulator().departVehicle(current.sessionId()), "Recovered departure");
                require(runtime.simulator().arriveAtExit(current.sessionId()), "Recovered exit approach");
                var session = runtime.service().getActiveSessions().stream().filter(s -> s.id().equals(trip.sessionId())).findFirst().orElseThrow();
                String exit = runtime.layout().gatesFor(session.actualSpaceId(), false).getFirst().id();
                require(runtime.simulator().payAndExit(session.id(), exit, "CARD").gateAllowed(), "Recovered digital settlement");
            }
            require(runtime.service().getActiveSessions().isEmpty(), "Unfinished visits remain after recovery flow");
            System.out.println("PASS: automatic checkpoint -> forced termination -> exact state/time/device recovery -> six completed visits");
        }
    }

    /** Selects a sample using its documented launch name. 中文：按文档中的启动名称选择机场样例。 */
    private static AirportLayout airport(String id) { return id.equals("regional") ? DemoAirports.regional() : DemoAirports.mia(); }
    /** Fails with an actionable cross-process condition. 中文：报告跨进程验收条件。 */
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

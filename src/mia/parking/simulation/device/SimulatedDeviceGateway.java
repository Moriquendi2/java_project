/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.device;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.ExitRequest;
import mia.parking.core.domain.SpaceEvent;
import mia.parking.core.port.DeviceGateway;
import mia.parking.core.port.DeviceSnapshot;
import mia.parking.core.port.DeviceSnapshot.Kind;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.port.Clock;
import java.time.Instant;
import mia.parking.core.port.DeviceSpaceStatus;

/** Small in-memory device adapter used while the physical devices are simulated.
 * 中文：在内存中模拟闸机和车位设备的状态及控制命令。
 */
public final class SimulatedDeviceGateway implements DeviceGateway {
    private final Map<String, DeviceSpaceStatus> spaces = new LinkedHashMap<>();
    private final Map<String, Boolean> gates = new LinkedHashMap<>();
    private final Map<String, Boolean> devicesOnline = new LinkedHashMap<>();
    private final Map<String, String> displayedRoutes = new LinkedHashMap<>();
    private final Map<String, DeviceSnapshot> inventory = new LinkedHashMap<>();
    private final Map<String, Instant> gateDeadlines = new LinkedHashMap<>();
    private AirportLayout layout;
    private Clock clock = Instant::now;

    /** Registers devices from actual airport entities without resetting reported states.
     * 中文：根据实际机场实体登记设备，不重置已上报的状态。
     */
    public synchronized void configure(AirportLayout layout, Clock clock) {
        this.layout = layout;
        this.clock = clock;
        for (var space : layout.spaces()) {
            spaces.putIfAbsent(space.id(), new DeviceSpaceStatus(space.id(), true, false, null));
            register("CAM-" + space.id(), Kind.CAMERA, space.zoneId(), space.id(), null);
            register("SNR-" + space.id(), Kind.SENSOR, space.zoneId(), space.id(), null);
        }
        for (var gate : layout.gates()) {
            register("BAR-" + gate.id(), Kind.GATE, null, null, gate.id());
            register("CAM-GATE-" + gate.id(), Kind.CAMERA, null, null, gate.id());
            if (gate.entryAllowed()) register("TERM-ENTRY-" + gate.id(), Kind.ENTRY_TERMINAL, null, null, gate.id());
            if (gate.exitAllowed()) register("TERM-PAY-" + gate.id(), Kind.PAYMENT_TERMINAL, null, null, gate.id());
        }
    }

    /** Registers a known device once. 中文：仅登记一次已知设备。 */
    private void register(String id, Kind kind, String zone, String space, String gate) {
        devicesOnline.putIfAbsent(id, true);
        inventory.putIfAbsent(id, new DeviceSnapshot(id, kind, zone, space, gate, true, false, "READY", clock.now()));
    }

    /** Records a real simulated operation for the equipment ledger. 中文：记录真实模拟操作供设备台账显示。 */
    private void record(String id, String event) {
        DeviceSnapshot previous = inventory.get(id);
        if (previous != null) inventory.put(id, new DeviceSnapshot(id, previous.kind(), previous.zoneId(),
                previous.spaceId(), previous.gateId(), isDeviceOnline(id), false, event, clock.now()));
    }

    /** Enumerates health and gate positions using the shared clock. 中文：按统一时钟枚举健康及闸杆位置。 */
    @Override public synchronized List<DeviceSnapshot> queryDevices() {
        List<DeviceSnapshot> result = new ArrayList<>();
        for (DeviceSnapshot device : inventory.values()) {
            boolean open = device.kind() == Kind.GATE && isGateOpen(device.gateId());
            DeviceSnapshot latest = inventory.get(device.id());
            result.add(new DeviceSnapshot(device.id(), device.kind(), device.zoneId(), device.spaceId(), device.gateId(),
                    isDeviceOnline(device.id()), open, latest.lastEvent(), latest.lastEventAt()));
        }
        return List.copyOf(result);
    }

    /**
     * 中文：设置指定闸机的模拟开关状态。
     */
    @Override
    public synchronized void setGateOpen(String gateId, boolean open) {
        if (layout != null && layout.gates().stream().noneMatch(g -> g.id().equals(gateId))) return;
        if (open && !isDeviceOnline("BAR-" + gateId)) return;
        gates.put(gateId, open);
        if (open) gateDeadlines.put(gateId, clock.now().plusSeconds(2)); else gateDeadlines.remove(gateId);
        devicesOnline.putIfAbsent("BAR-" + gateId, true);
        record("BAR-" + gateId, open ? "OPEN" : "CLOSE");
    }

    /**
     * 中文：更新车位启停状态并同步下发设备命令。
     */
    @Override
    public synchronized void setSpaceEnabled(String spaceId, boolean enabled) {
        DeviceSpaceStatus current = spaces.get(spaceId);
        spaces.put(spaceId, new DeviceSpaceStatus(spaceId, enabled,
                current != null && current.occupied(), current == null ? null : current.plate()));
        devicesOnline.putIfAbsent("CAM-" + spaceId, true);
        devicesOnline.putIfAbsent("SNR-" + spaceId, true);
        record("CAM-" + spaceId, enabled ? "ENABLED" : "DISABLED");
        record("SNR-" + spaceId, enabled ? "ENABLED" : "DISABLED");
    }

    @Override
    public synchronized List<DeviceSpaceStatus> querySpaceStatus() {
        return new ArrayList<>(spaces.values());
    }

    /** Updates the simulated sensor state for a scenario.
     * 中文：记录模拟设备上报的车位状态。
     */
    public synchronized void reportSpaceStatus(DeviceSpaceStatus status) {
        spaces.put(status.spaceId(), status);
        devicesOnline.putIfAbsent("CAM-" + status.spaceId(), true);
        devicesOnline.putIfAbsent("SNR-" + status.spaceId(), true);
    }

    /** Restores the simulated hardware checkpoint; real gateways instead query live hardware.
     * 中文：恢复模拟硬件检查点；真实设备适配器应直接读取现场硬件。
     */
    public synchronized void restoreState(List<DeviceSpaceStatus> reports, List<DeviceSnapshot> devices) {
        for (DeviceSpaceStatus report : reports) if (spaces.containsKey(report.spaceId())) reportSpaceStatus(report);
        for (DeviceSnapshot device : devices) if (inventory.containsKey(device.id())) {
            devicesOnline.put(device.id(), device.online());
            inventory.put(device.id(), new DeviceSnapshot(device.id(), device.kind(), device.zoneId(), device.spaceId(),
                    device.gateId(), device.online(), false, device.lastEvent(), device.lastEventAt()));
        }
        gates.clear(); gateDeadlines.clear();
    }

    /** Returns whether a simulated gate is open.
     * 中文：查询指定模拟闸机是否开启。
     */
    public synchronized boolean isGateOpen(String gateId) {
        Instant deadline = gateDeadlines.get(gateId);
        if (deadline != null && !clock.now().isBefore(deadline)) setGateOpen(gateId, false);
        return gates.getOrDefault(gateId, false);
    }

    /** Simulates camera and sensor recognition when a vehicle parks. 中文：模拟摄像头和传感器检测车辆入位。 */
    public synchronized SpaceEvent detectArrival(String spaceId, String plate) {
        DeviceSpaceStatus current = spaces.get(spaceId);
        if (current == null || current.occupied() || !current.enabled() || !isDeviceOnline("CAM-" + spaceId)
                || !isDeviceOnline("SNR-" + spaceId)) {
            return null;
        }
        spaces.put(spaceId, new DeviceSpaceStatus(spaceId, true, true, plate));
        record("CAM-" + spaceId, "ARRIVAL"); record("SNR-" + spaceId, "ARRIVAL");
        return new SpaceEvent(SpaceEvent.Type.ARRIVAL, spaceId, plate, clock.now());
    }

    /** Simulates camera and sensor recognition when a vehicle leaves. 中文：模拟摄像头和传感器检测车辆离位。 */
    public synchronized SpaceEvent detectDeparture(String spaceId, String plate) {
        DeviceSpaceStatus current = spaces.get(spaceId);
        if (current == null || !current.occupied() || !java.util.Objects.equals(current.plate(), plate)
                || !isDeviceOnline("CAM-" + spaceId) || !isDeviceOnline("SNR-" + spaceId)) {
            return null;
        }
        spaces.put(spaceId, new DeviceSpaceStatus(spaceId, current.enabled(), false, null));
        record("CAM-" + spaceId, "DEPARTURE"); record("SNR-" + spaceId, "DEPARTURE");
        return new SpaceEvent(SpaceEvent.Type.DEPARTURE, spaceId, plate, clock.now());
    }

    /** Reports a simulated sensor or camera failure. 中文：报告模拟摄像头或传感器故障。 */
    public synchronized SpaceEvent failDevice(String spaceId, String deviceId, String plate) {
        devicesOnline.put(deviceId, false);
        record(deviceId, "FAILURE");
        DeviceSpaceStatus current = spaces.get(spaceId);
        if (current != null) {
            spaces.put(spaceId, new DeviceSpaceStatus(spaceId, false, current.occupied(), current.plate()));
        }
        return new SpaceEvent(SpaceEvent.Type.DEVICE_FAILURE, spaceId, plate, null);
    }

    /** Checks current health without changing the device. 中文：检查当前设备健康状态，不改变在线状态。 */
    public synchronized boolean selfTest(String deviceId) {
        boolean passed = isDeviceOnline(deviceId);
        record(deviceId, passed ? "SELF_TEST_OK" : "SELF_TEST_FAILED");
        return passed;
    }

    /** Restarts the selected simulated device, then checks it. 中文：重启指定模拟设备后执行自检。 */
    public synchronized boolean restartDevice(String deviceId) {
        devicesOnline.put(deviceId, true);
        record(deviceId, "RESTART");
        return isDeviceOnline(deviceId);
    }

    /** Returns whether a simulated device is online. 中文：查询模拟设备是否在线。 */
    public synchronized boolean isDeviceOnline(String deviceId) {
        return devicesOnline.getOrDefault(deviceId, true);
    }

    /** Captures a digital payment result at an exit terminal. 中文：模拟出口支付终端采集数字支付结果。 */
    @Override public synchronized boolean capturePayment(String gateId, String method) {
        if (layout != null && layout.gates().stream().noneMatch(g -> g.id().equals(gateId) && g.exitAllowed())
                || !isDeviceOnline("BAR-" + gateId)) {
            return false;
        }
        return switch (method == null ? "" : method) {
            case "AUTO_DEBIT", "MONTHLY_DEBIT", "MONTHLY_PASS" -> true;
            case "CARD", "MOBILE", "SUBSCRIPTION", "AUTO" -> isDeviceOnline("TERM-PAY-" + gateId);
            default -> false;
        };
    }

    /** Simulates entry-terminal camera and data acquisition. 中文：模拟入口摄像头与采集终端读取入场资料。 */
    public synchronized EntryRequest captureEntry(EntryRequest request) {
        String gate = request.entryGateId();
        if ((layout != null && layout.gates().stream().noneMatch(g -> g.id().equals(gate) && g.entryAllowed()))
                || !isDeviceOnline("BAR-" + gate) || !isDeviceOnline("CAM-GATE-" + gate)
                || !isDeviceOnline("TERM-ENTRY-" + gate)) {
            return null;
        }
        record("CAM-GATE-" + gate, "ENTRY"); record("TERM-ENTRY-" + gate, "ENTRY");
        return request;
    }

    /** Simulates exit-camera plate recognition. 中文：模拟出口摄像头识别车牌。 */
    public synchronized ExitRequest captureExit(ExitRequest request) {
        String gate = request.exitGateId();
        record("CAM-GATE-" + gate, "EXIT"); record("TERM-PAY-" + gate, "PAYMENT");
        return (layout == null || layout.gates().stream().anyMatch(g -> g.id().equals(gate) && g.exitAllowed()))
                && isDeviceOnline("CAM-GATE-" + gate) ? request : null;
    }

    /** Sends the route to the simulated user display. 中文：向模拟用户终端发送车位导航路线。 */
    @Override public synchronized void displayRoute(String sessionId, String route) {
        displayedRoutes.put(sessionId, route);
    }

    /** Returns the route last sent to a simulated display. 中文：查询已发送给用户终端的路线。 */
    public synchronized String displayedRoute(String sessionId) {
        return displayedRoutes.get(sessionId);
    }
}

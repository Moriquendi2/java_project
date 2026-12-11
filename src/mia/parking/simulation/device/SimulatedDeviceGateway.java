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
public class SimulatedDeviceGateway implements DeviceGateway {
    private final Map<String, DeviceSpaceStatus> spaces = new LinkedHashMap<>();
    private final Map<String, Boolean> gates = new LinkedHashMap<>();
    private final Map<String, Boolean> devicesOnline = new LinkedHashMap<>();
    private final Map<String, String> displayedRoutes = new LinkedHashMap<>();
    private final Map<String, DeviceSnapshot> inventory = new LinkedHashMap<>();
    private final Map<String, Instant> gateDeadlines = new LinkedHashMap<>();
    private AirportLayout layout;
    private DeviceStateStore stateStore;
    private final Map<String, java.math.BigDecimal> monthlyDebits = new LinkedHashMap<>();
    private boolean monthlyDebitApproved = true;
    private Clock clock = Instant::now;

    /** Attaches durable physical evidence, validating airport and space identities.
     * 中文：接入独立现场证据，检查机场与车位编号。 */
    public synchronized void attachStateStore(DeviceStateStore store) {
        attachStateStore(store,true);
    }
    /** Allows an explicitly replaced offline layout to establish a new baseline.
     * 中文：显式更换离线布局时允许建立新基线。 */
    public synchronized void attachStateStore(DeviceStateStore store,boolean restore) {
        (restore?store.load():java.util.Optional.<DeviceStateStore.State>empty()).ifPresent(saved -> {
            if (!layout.id().equals(saved.airport()) || !spaces.keySet().equals(saved.spaces().stream()
                    .map(DeviceSpaceStatus::spaceId).collect(java.util.stream.Collectors.toSet())))
                throw new IllegalStateException("Independent device evidence does not match airport layout.");
            restoreState(saved.spaces(), saved.devices()); monthlyDebits.putAll(saved.debits());
        });
        stateStore = store; persistPhysicalState();
    }
    /** Saves before returning physical events. 中文：物理事件返回前保存现场。 */
    private void persistPhysicalState() {
        if (stateStore != null) stateStore.save(new DeviceStateStore.State(layout.id(),
                List.copyOf(spaces.values()), List.copyOf(inventory.values()), Map.copyOf(monthlyDebits)));
    }
    /** Selects the demonstrable bank result. 中文：设置演示扣款结果。 */
    public synchronized void setMonthlyDebitApproved(boolean approved) { monthlyDebitApproved = approved; }
    /** Reads the demonstrable bank result. 中文：读取演示扣款结果。 */
    public synchronized boolean monthlyDebitApproved() { return monthlyDebitApproved; }
    /** Uses a durable stable bill key to prevent duplicate successful debits.
     * 中文：使用稳定账单编号和独立成功凭证防止重复扣款。 */
    @Override public synchronized boolean captureMonthlyDebit(String bill, String member, java.math.BigDecimal amount) {
        if (monthlyDebits.containsKey(bill)) {
            if (monthlyDebits.get(bill).compareTo(amount) != 0) throw new IllegalStateException("Monthly bill amount changed: " + bill);
            return true;
        }
        if (!monthlyDebitApproved) return false;
        monthlyDebits.put(bill, amount);
        try { persistPhysicalState(); }
        catch(RuntimeException failure){monthlyDebits.remove(bill);throw failure;}
        return true;
    }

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
    /** Reads one device without rebuilding the full inventory. 中文：读取单设备，不重建全网台账。 */
    @Override public synchronized java.util.Optional<DeviceSnapshot> findDevice(String id) {
        var d=inventory.get(id);return d==null?java.util.Optional.empty():java.util.Optional.of(new DeviceSnapshot(d.id(),d.kind(),d.zoneId(),d.spaceId(),d.gateId(),isDeviceOnline(id),d.open(),d.lastEvent(),d.lastEventAt()));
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
        persistPhysicalState();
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
        persistPhysicalState();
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
        plate = plate == null ? null : plate.trim().toUpperCase(java.util.Locale.ROOT);
        DeviceSpaceStatus current = spaces.get(spaceId);
        if (current == null || current.occupied() || !current.enabled() || !isDeviceOnline("CAM-" + spaceId)
                || !isDeviceOnline("SNR-" + spaceId)) {
            return null;
        }
        spaces.put(spaceId, new DeviceSpaceStatus(spaceId, true, true, plate));
        record("CAM-" + spaceId, "ARRIVAL"); record("SNR-" + spaceId, "ARRIVAL");
        persistPhysicalState();
        return new SpaceEvent(SpaceEvent.Type.ARRIVAL, spaceId, plate, clock.now());
    }

    /** Simulates camera and sensor recognition when a vehicle leaves. 中文：模拟摄像头和传感器检测车辆离位。 */
    public synchronized SpaceEvent detectDeparture(String spaceId, String plate) {
        plate = plate == null ? null : plate.trim().toUpperCase(java.util.Locale.ROOT);
        DeviceSpaceStatus current = spaces.get(spaceId);
        if (current == null || !current.occupied() || (current.plate() == null || !current.plate().trim().equalsIgnoreCase(plate))
                || !isDeviceOnline("CAM-" + spaceId) || !isDeviceOnline("SNR-" + spaceId)) {
            return null;
        }
        spaces.put(spaceId, new DeviceSpaceStatus(spaceId, current.enabled(), false, null));
        record("CAM-" + spaceId, "DEPARTURE"); record("SNR-" + spaceId, "DEPARTURE");
        persistPhysicalState();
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
        persistPhysicalState();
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
        persistPhysicalState();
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

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;
import java.util.List;
import mia.parking.core.port.DeviceSnapshot;

/** Small cache snapshot used by the recovery module.
 * 中文：封装停车运行状态的恢复快照。
 */
public record ParkingStateSnapshot(
        Instant savedAt,
        List<ParkingSpace> spaces,
        List<ParkingSession> sessions,
        List<Incident> incidents,
        List<SpaceSensorState> deviceStatuses,
        AirportLayout airportLayout,
        List<DeviceSnapshot> devices) implements java.io.Serializable {
    /**
     * 中文：复制集合，确保恢复快照不可变。
     */
    public ParkingStateSnapshot {
        spaces = List.copyOf(spaces);
        sessions = List.copyOf(sessions);
        incidents = List.copyOf(incidents);
        deviceStatuses = List.copyOf(deviceStatuses);
        devices = List.copyOf(devices);
    }

    /** Keeps adapters that do not store physical-device reports source compatible.
     * 中文：兼容尚未保存物理设备报告的快照调用方。
     */
    public ParkingStateSnapshot(Instant savedAt, List<ParkingSpace> spaces,
                                List<ParkingSession> sessions, List<Incident> incidents) {
        this(savedAt, spaces, sessions, incidents, List.of(), null, List.of());
    }

    /** Preserves the sensor-checkpoint constructor. 中文：兼容仅包含传感器检查点的构造方法。 */
    public ParkingStateSnapshot(Instant savedAt, List<ParkingSpace> spaces, List<ParkingSession> sessions,
                                List<Incident> incidents, List<SpaceSensorState> deviceStatuses) {
        this(savedAt, spaces, sessions, incidents, deviceStatuses, null, List.of());
    }
}

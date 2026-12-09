/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.port;

import java.time.Instant;

/** Read-only individual device status for the control centre. 中文：控制中心使用的单设备只读状态。 */
public record DeviceSnapshot(String id, Kind kind, String zoneId, String spaceId, String gateId,
                             boolean online, boolean open, String lastEvent, Instant lastEventAt) implements java.io.Serializable {
    /** Device roles actually simulated by the gateway. 中文：网关实际模拟的设备职责。 */
    public enum Kind { CAMERA, SENSOR, GATE, ENTRY_TERMINAL, PAYMENT_TERMINAL }
}

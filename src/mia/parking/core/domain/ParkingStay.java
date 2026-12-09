/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Duration;
import java.time.Instant;

/** One sensor-confirmed occupancy interval; moves between spaces are separate stays.
 * 中文：一次传感器确认的占用区间；移动车位会形成新的区间。
 */
public record ParkingStay(String spaceId, Instant parkedAt, Instant leftAt) implements java.io.Serializable {
    /** Measures occupancy only, excluding the drive to another space or gate.
     * 中文：只计算实际占位时间，排除前往另一车位或闸口的行驶时间。
     */
    public Duration durationUntil(Instant now) {
        Instant end = leftAt == null ? now : leftAt;
        return end.isBefore(parkedAt) ? Duration.ZERO : Duration.between(parkedAt, end);
    }
}

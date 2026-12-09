/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** One vehicle visit, including assigned and actually occupied spaces.
 * 中文：记录车辆从入场到停车、离场结算的会话状态。
 */
public record ParkingSession(
        String id,
        EntryRequest entry,
        String assignedSpaceId,
        String actualSpaceId,
        Instant enteredAt,
        Instant parkedAt,
        Instant leftSpaceAt,
        Instant exitedAt,
        Duration actualParkingDuration,
        List<ParkingStay> stays,
        boolean relocating) implements java.io.Serializable {
    /** Copies the occupancy history. 中文：复制实际占用历史，避免被外部修改。 */
    public ParkingSession { stays = List.copyOf(stays); }

    /** Preserves the original constructor used by the UI, statistics and B module.
     * 中文：兼容界面、统计和 B 模块已经使用的原构造方法。
     */
    public ParkingSession(String id, EntryRequest entry, String assignedSpaceId, String actualSpaceId,
                          Instant enteredAt, Instant parkedAt, Instant leftSpaceAt, Instant exitedAt,
                          Duration actualParkingDuration) {
        this(id, entry, assignedSpaceId, actualSpaceId, enteredAt, parkedAt, leftSpaceAt, exitedAt,
                actualParkingDuration, actualSpaceId == null || parkedAt == null ? List.of()
                        : List.of(new ParkingStay(actualSpaceId, parkedAt, leftSpaceAt)), false);
    }

    /** Returns total measured parking, including previous corrected stays.
     * 中文：汇总实际停车时间，包含错停整改前的占位区间。
     */
    public Duration parkingDurationUntil(Instant now) {
        return stays.stream().map(stay -> stay.durationUntil(now)).reduce(Duration.ZERO, Duration::plus);
    }
}

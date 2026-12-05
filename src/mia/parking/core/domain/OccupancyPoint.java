/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;
import java.util.Map;

/** Time-weighted physical occupancy within a reporting bucket. 中文：一个统计时间段中按实际停车时长加权的占用率。 */
public record OccupancyPoint(Instant from, Instant to, double totalPercent, Map<String, Double> zonePercents) {
    /** Copies zone percentages. 中文：复制分区统计以保持结果不可变。 */
    public OccupancyPoint {
        zonePercents = Map.copyOf(zonePercents);
    }
}

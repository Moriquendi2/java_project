/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.scenario;

/** Editable controls for the demonstration traffic generator.
 * 中文：保存车辆并发量、到达频率、分区比例和异常设置。
 */
public record SimulationSettings(
        int maxConcurrentVehicles,
        int arrivalIntervalSeconds,
        int parkingDurationMinutes,
        int travelDurationMinutes,
        int timeMultiplier,
        java.util.Map<String, Integer> zoneWeights,
        int anomalyPercent,
        Anomaly anomaly) {

    /** Kinds of exceptional flows available to the simulator. 中文：列出场景仿真支持的异常类型。 */
    public enum Anomaly {
        NONE, MISPARK, ACCESSIBLE_SPACE_VIOLATION, DEVICE_FAILURE, OVERSTAY,
        DRIVING_TIMEOUT, EXIT_DRIVING_TIMEOUT
    }

    /** Returns a safe default preset. 中文：创建适用于默认 MIA 演示布局的初始参数。 */
    public static SimulationSettings defaults() {
        return new SimulationSettings(100, 48, 30, 3, 4, 33, 34, 33, 10, Anomaly.MISPARK);
    }

    /** Preserves the old MIA demonstration constructor. 中文：兼容旧 MIA 演示构造入口。 */
    public SimulationSettings(int concurrent, int arrival, int stay, int travel, int rate,
                              int a, int b, int c, int anomalyPercent, Anomaly anomaly) {
        this(concurrent, arrival, stay, travel, rate, java.util.Map.of("A", a, "B", b, "C", c), anomalyPercent, anomaly);
    }
    /** Returns legacy MIA A weight. 中文：读取旧 MIA A 区权重。 */
    public int zoneAWeight() { return zoneWeights.getOrDefault("A", 0); }
    /** Returns legacy MIA B weight. 中文：读取旧 MIA B 区权重。 */
    public int zoneBWeight() { return zoneWeights.getOrDefault("B", 0); }
    /** Returns legacy MIA C weight. 中文：读取旧 MIA C 区权重。 */
    public int zoneCWeight() { return zoneWeights.getOrDefault("C", 0); }

    /** Clamps UI values to useful ranges. 中文：限制仿真参数在可用范围内。 */
    public SimulationSettings {
        maxConcurrentVehicles = Math.max(1, Math.min(maxConcurrentVehicles, 100));
        arrivalIntervalSeconds = Math.max(1, Math.min(arrivalIntervalSeconds, 3600));
        parkingDurationMinutes = Math.max(1, Math.min(parkingDurationMinutes, 10080));
        travelDurationMinutes = Math.max(1, Math.min(travelDurationMinutes, 120));
        timeMultiplier = Math.max(1, Math.min(timeMultiplier, 120));
        java.util.Map<String, Integer> weights = new java.util.LinkedHashMap<>();
        zoneWeights.forEach((id, weight) -> weights.put(id, Math.max(0, Math.min(100, weight))));
        zoneWeights = java.util.Collections.unmodifiableMap(weights);
        anomalyPercent = Math.max(0, Math.min(anomalyPercent, 100));
        anomaly = anomaly == null ? Anomaly.NONE : anomaly;
    }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

/** Sensor report saved alongside the running cache for simulated-device recovery.
 * 中文：随运行缓存保存的模拟车位传感器报告。
 */
public record SpaceSensorState(String spaceId, boolean enabled, boolean occupied, String plate)
        implements java.io.Serializable { }

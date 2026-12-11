/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.port;

import java.util.List;

/** Boundary for gate and parking-space device commands and status queries.
 * 中文：定义闸机与车位设备的控制和状态查询接口。
 */
public interface DeviceGateway {
    /** Finds one registered device. 中文：查询单个已登记设备，允许网关优化台账访问。 */
    default java.util.Optional<DeviceSnapshot> findDevice(String id) { return queryDevices().stream().filter(d->d.id().equals(id)).findFirst(); }
    /** Returns device self-test health without changing space availability. 中文：自检返回健康结果，不改变车位启停。 */
    default boolean selfTest(String id){return queryDevices().stream().anyMatch(d->d.id().equals(id)&&d.online());}
    /** Collects one monthly bill by a stable idempotency key. 中文：按稳定幂等编号扣取一张月账单。 */
    default boolean captureMonthlyDebit(String billId,String membershipId,java.math.BigDecimal amount){return false;}
    /**
     * 中文：设置指定闸机的模拟开关状态。
     */
    void setGateOpen(String gateId, boolean open);

    /**
     * 中文：更新车位启停状态并同步下发设备命令。
     */
    void setSpaceEnabled(String spaceId, boolean enabled);

    List<DeviceSpaceStatus> querySpaceStatus();

    /** Returns individual devices and their current health. 中文：返回各个设备及其当前健康状态。 */
    List<DeviceSnapshot> queryDevices();

    /** Sends entry or exit guidance when the device supports it. 中文：设备支持时下发入位或出场路线。 */
    default void displayRoute(String sessionId, String route) { }

    /** Returns the exit terminal's simulated payment decision. */
    default boolean capturePayment(String gateId, String method) { return true; }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import mia.parking.core.port.Clock;
import mia.parking.core.port.DeviceGateway;
import mia.parking.core.port.ParkingRepository;
import mia.parking.core.port.SnapshotStore;

/** Compatibility name retained for the existing C-module callers.
 * 中文：为现有 C 模块调用方保留的兼容名称；业务逻辑由正式 A 核心实现。
 */
public final class DemoParkingControlService extends DefaultParkingControlService {
    /** Connects the original constructor to the completed A-module rules.
     * 中文：将原有构造方法接到 A 模块规则实现。
     */
    public DemoParkingControlService(ParkingRepository repository, SnapshotStore snapshots,
                                     Clock clock, DeviceGateway devices) {
        super(repository, snapshots, clock, devices);
    }
}

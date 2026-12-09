/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

/** Optional schedule data used to choose a space for an imminent flight.
 * 中文：供分配算法判断航班紧迫度的可选航班资料。
 */
public record FlightInfo(String number, String terminalId, String airline,
                         Instant scheduledAt, Direction direction) {
    /** Distinguishes a departure from a pickup. 中文：区分出发航班和接机航班。 */
    public enum Direction { DEPARTURE, ARRIVAL }
}

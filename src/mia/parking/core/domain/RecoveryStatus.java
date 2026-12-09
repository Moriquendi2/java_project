/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

/** Live backup information displayed by the control centre.
 * 中文：供控制中心显示的实时备份与恢复信息。
 */
public record RecoveryStatus(Instant lastSavedAt, Instant restoredAt, int restoredSessions,
                              String storage, String lastError) { }

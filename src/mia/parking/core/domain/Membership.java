/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.time.Instant;

/** Editable membership; visits retain their own admitted category.
 * 中文：可编辑会员资料；已入场会话保留原类别。
 */
public record Membership(String id, UserCategory category, Instant validFrom, Instant validUntil, boolean enabled) {
    /** Validates identifiers and the half-open validity interval. 中文：校验编号及左闭右开的有效期。 */
    public Membership {
        if (id == null || id.isBlank() || id.trim().length() > 50) throw new IllegalArgumentException("Membership ID is required (max 50 characters).");
        id = id.trim();
        if (category == null || category == UserCategory.OCCASIONAL) throw new IllegalArgumentException("Select a membership category.");
        if (validFrom == null || validUntil != null && !validUntil.isAfter(validFrom)) throw new IllegalArgumentException("Valid until must be after valid from.");
    }
    /** Tests current eligibility. 中文：判断指定时刻是否有效。 */
    public boolean activeAt(Instant at) { return enabled && !at.isBefore(validFrom) && (validUntil == null || at.isBefore(validUntil)); }
}

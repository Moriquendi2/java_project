/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.scenario;

import java.util.Map;

/** Provides a small grid-distance model for the built-in MIA demo layout.
 * 中文：按默认 MIA 分区、车道、车位和闸口位置估算场内路线距离。
 */
final class MiaParkingLayout {
    private static final int SPACE_COLUMNS_PER_AISLE = 12;
    private static final Map<String, Integer> ZONES = Map.of("A", 0, "B", 1, "C", 2);
    private static final Map<String, Integer> AISLES = Map.of("X", 0, "Y", 1, "Z", 2, "W", 3);
    private static final Map<String, Integer> GATES = Map.of("WEST", 0, "EAST", 1, "SOUTH", 2);

    /** Prevents construction of this stateless layout helper. 中文：禁止创建无状态布局工具的实例。 */
    private MiaParkingLayout() {
    }

    /** Converts a gate and space id into a Manhattan distance. 中文：计算闸口至车位的网格距离。 */
    static int distance(String gateId, String spaceId) {
        int gate = GATES.getOrDefault(gateId, GATES.get("SOUTH"));
        int[] space = spacePosition(spaceId);
        int gateX = gate * SPACE_COLUMNS_PER_AISLE + SPACE_COLUMNS_PER_AISLE / 2;
        int gateY = AISLES.size();
        return Math.abs(gateX - space[0]) + Math.abs(gateY - space[1]);
    }

    /** Parses a default space id and returns its grid coordinate. 中文：解析默认车位编号并返回网格坐标。 */
    private static int[] spacePosition(String spaceId) {
        if (spaceId != null) {
            String[] parts = spaceId.split("-");
            if (parts.length == 2 && parts[1].length() >= 2) {
                Integer zone = ZONES.get(parts[0]);
                Integer aisle = AISLES.get(parts[1].substring(0, 1));
                try {
                    int number = Integer.parseInt(parts[1].substring(1));
                    if (zone != null && aisle != null && number >= 1 && number <= 24) {
                        return new int[]{zone * SPACE_COLUMNS_PER_AISLE + number - 1, aisle};
                    }
                } catch (NumberFormatException ignored) {
                    // Use a safe route for non-demo identifiers.
                }
            }
        }
        return new int[]{SPACE_COLUMNS_PER_AISLE, AISLES.size() / 2};
    }
}

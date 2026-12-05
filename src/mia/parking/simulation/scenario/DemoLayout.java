/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.scenario;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mia.parking.core.domain.ParkingSpace;

/** Runtime-only MIA demonstration layout, independent of XML and JDBC.
 * 中文：保存本次运行的 MIA 演示车位及闸口距离，不负责 XML 或数据库初始化。
 */
public record DemoLayout(List<ParkingSpace> spaces, Map<String, Map<String, Integer>> gateDistances) {
    public static final List<String> GATES = List.of("WEST", "EAST", "SOUTH");

    /** Validates and copies a complete layout before applying it. 中文：应用前校验并复制完整布局。 */
    public DemoLayout {
        spaces = List.copyOf(spaces);
        if (spaces.isEmpty() || spaces.stream().map(ParkingSpace::id).distinct().count() != spaces.size()) {
            throw new IllegalArgumentException("A layout needs uniquely numbered spaces.");
        }
        Map<String, Map<String, Integer>> copy = new LinkedHashMap<>();
        for (ParkingSpace space : spaces) {
            Map<String, Integer> distances = gateDistances.get(space.id());
            if (distances == null || !distances.keySet().equals(java.util.Set.copyOf(GATES))
                    || distances.values().stream().anyMatch(value -> value == null || value <= 0)) {
                throw new IllegalArgumentException("Every space needs positive distances to all three gates.");
            }
            copy.put(space.id(), Map.copyOf(distances));
        }
        gateDistances = Map.copyOf(copy);
    }

    /** Creates grid-based initial distances, in metres. 中文：按默认网格生成以米计的初始闸口距离。 */
    public static DemoLayout fromSpaces(List<ParkingSpace> spaces) {
        Map<String, Map<String, Integer>> distances = new LinkedHashMap<>();
        for (ParkingSpace space : spaces) {
            Map<String, Integer> routes = new LinkedHashMap<>();
            for (String gate : GATES) routes.put(gate, Math.max(20, MiaParkingLayout.distance(gate, space.id()) * 20));
            distances.put(space.id(), routes);
        }
        return new DemoLayout(spaces, distances);
    }

    /** Converts the legacy sample to the shared contract. 中文：把旧样例转换为共享布局契约。 */
    public mia.parking.core.domain.AirportLayout airportLayout() {
        return DemoAirports.fromSpaces(spaces, gateDistances);
    }

    /** Scales physical distance to the selected longest-route time. 中文：根据实际路线距离和最长路线时间换算分钟数。 */
    public int travelMinutes(String gate, String spaceId, int longestRouteMinutes) {
        int longest = gateDistances.values().stream().flatMap(map -> map.values().stream())
                .mapToInt(Integer::intValue).max().orElse(1);
        return Math.max(1, (int) Math.ceil(longestRouteMinutes
                * gateDistances.get(spaceId).get(gate) / (double) longest));
    }
}

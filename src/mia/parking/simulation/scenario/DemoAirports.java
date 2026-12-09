/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.simulation.scenario;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.AirportLayout.*;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingSpaceCategory;

/** Explicit temporary fixtures; production airport data belongs to XML initialization and JDBC.
 * 中文：明确标识的临时演示样例；正式机场资料由 XML 初始化和 JDBC 提供。
 */
public final class DemoAirports {
    /** Prevents utility construction. 中文：禁止创建样例工具实例。 */
    private DemoAirports() { }

    /** Builds the reference MIA layout and its HTML-shaped geometry. 中文：构建参考 MIA 布局及 HTML 轮廓。 */
    public static AirportLayout mia() {
        List<Terminal> terminals = new ArrayList<>();
        for (int n = 1; n <= 6; n++) terminals.add(new Terminal("" + n, "Hall " + n));
        var zones = List.of(new Zone("A", "Zone A", List.of("1", "2")), new Zone("B", "Zone B", List.of("3", "4")),
                new Zone("C", "Zone C", List.of("5", "6")));
        var gates = List.of(new Gate("WEST", "WEST GATE", GateType.BOTH), new Gate("EAST", "EAST GATE", GateType.BOTH),
                new Gate("SOUTH", "SOUTH GATE", GateType.BOTH));
        List<Space> spaces = new ArrayList<>();
        for (String zone : List.of("A", "B", "C")) for (String aisle : List.of("X", "Y", "Z", "W")) {
            for (int n = 1; n <= 12; n++) {
                ParkingSpaceCategory category = switch (n % 11) {
                    case 0 -> ParkingSpaceCategory.PROFESSIONAL_TRANSPORT; case 2 -> ParkingSpaceCategory.COMMERCIAL;
                    case 4 -> ParkingSpaceCategory.AIRLINE_RESERVED; case 6 -> ParkingSpaceCategory.EMPLOYEE_RESERVED;
                    case 8 -> ParkingSpaceCategory.MOTORCYCLE; default -> ParkingSpaceCategory.GENERAL;
                };
                spaces.add(new Space(zone + "-" + aisle + String.format(java.util.Locale.ROOT, "%02d", n), zone, aisle,
                        "" + n, category, zone.equals("C"), n == 7, n % 4 == 0 || n == 5 || n == 6 || n == 11));
            }
        }
        Map<String, MapNode> shapes = new LinkedHashMap<>();
        shapes.put("terminal:1", polygon(224, 291, 110,295,225,180,340,295,225,410));
        shapes.put("terminal:2", polygon(340, 181, 225,180,340,65,455,180,340,295));
        shapes.put("terminal:3", polygon(513,128,455,65,572,65,572,190,455,190));
        shapes.put("terminal:4", polygon(631,128,572,65,690,65,690,190,572,190));
        shapes.put("terminal:5", polygon(804,181,690,190,805,65,920,180,805,295));
        shapes.put("terminal:6", polygon(920,295,805,295,920,180,1035,295,920,410));
        shapes.put("zone:A", polygon(373,315,225,410,455,410,455,190,340,295));
        shapes.put("zone:B", polygon(572,315,455,190,690,190,690,410,455,410));
        shapes.put("zone:C", polygon(772,315,690,190,805,295,920,410,690,410));
        shapes.put("gate:WEST", new MapNode(List.of(), point(157,527)));
        shapes.put("gate:EAST", new MapNode(List.of(), point(1034,527)));
        shapes.put("gate:SOUTH", new MapNode(List.of(), point(572,596)));
        List<List<Point>> roads = List.of(List.of(point(115,527),point(1085,527)), List.of(point(572,527),point(572,620)),
                List.of(point(345,410),point(345,527)),List.of(point(572,410),point(572,527)),List.of(point(803,410),point(803,527)));
        Map<String, Map<String, Integer>> driving = new LinkedHashMap<>();
        for (Space space : spaces) {
            Map<String, Integer> distances = new LinkedHashMap<>();
            for (Gate gate : gates) distances.put(gate.id(), Math.max(20, MiaParkingLayout.distance(gate.id(), space.id()) * 20));
            driving.put(space.id(), distances);
        }
        return make("MIA-01", "MIA", terminals, zones, gates, spaces, driving, shapes, roads);
    }

    /** Builds a structurally different airport with automatic map placement. 中文：构建结构不同且自动排布的机场。 */
    public static AirportLayout regional() {
        var terminals = List.of(new Terminal("DOM", "Domestic"), new Terminal("INT", "International"));
        var zones = List.of(new Zone("P-NORTH", "North Parking", List.of("DOM")), new Zone("L2", "Terminal Parking", List.of("DOM", "INT")),
                new Zone("REMOTE", "Remote Parking", List.of("INT")), new Zone("STAFF", "Staff Parking", List.of("DOM", "INT")));
        var gates = List.of(new Gate("IN-NORTH", "North Entrance", GateType.ENTRY), new Gate("IN-EAST", "East Entrance", GateType.ENTRY),
                new Gate("OUT-WEST", "West Exit", GateType.EXIT), new Gate("OUT-SOUTH", "South Exit", GateType.EXIT),
                new Gate("G-COMMON", "Shared Gate", GateType.BOTH));
        List<Space> spaces = new ArrayList<>();
        int[] capacities = {12,18,30,36};
        for (int z = 0; z < zones.size(); z++) for (int n = 1; n <= capacities[z]; n++) {
            String aisle = "Lane-" + (1 + (n - 1) / 9);
            spaces.add(new Space("R" + z + "_" + String.format(java.util.Locale.ROOT, "%03d", n), zones.get(z).id(), aisle,
                    "" + (1 + (n - 1) % 9), ParkingSpaceCategory.GENERAL, z == 2, n % 7 == 0, n % 5 == 0));
        }
        return make("REG-02", "Regional Airport", terminals, zones, gates, spaces, routes(spaces, gates), Map.of(), List.of());
    }

    /** Adapts legacy test records in this fixture boundary only. 中文：仅在样例边界兼容旧检查的车位记录。 */
    public static AirportLayout fromSpaces(List<ParkingSpace> input, Map<String, Map<String, Integer>> driving) {
        AirportLayout reference = mia();
        List<Space> spaces = new ArrayList<>();
        for (ParkingSpace state : input) {
            Space known = reference.space(state.id());
            String aisle = known == null ? "MAIN" : known.aisleCode();
            String number = known == null ? state.id() : known.number();
            spaces.add(new Space(state.id(), state.zoneId(), aisle, number, state.category(),
                    known != null && known.longStay(), state.accessible(), state.charging()));
        }
        var zones = input.stream().map(ParkingSpace::zoneId).distinct().sorted()
                .map(id -> new Zone(id, "Zone " + id, reference.zones().stream().filter(z -> z.id().equals(id))
                        .findFirst().map(Zone::terminalIds).orElse(List.of("3")))).toList();
        return make("DEMO", "Parking Demo", reference.terminals(), zones, reference.gates(), spaces,
                driving == null ? routes(spaces, reference.gates()) : driving, Map.of(), List.of());
    }

    /** Creates deterministic sample routes without interpreting identifiers. 中文：不解析编号，生成确定的样例路线。 */
    public static Map<String, Map<String, Integer>> routes(List<Space> spaces, List<Gate> gates) {
        Map<String, Map<String, Integer>> routes = new LinkedHashMap<>();
        for (int i = 0; i < spaces.size(); i++) {
            Map<String, Integer> row = new LinkedHashMap<>();
            for (int g = 0; g < gates.size(); g++) row.put(gates.get(g).id(), 160 + g * 100 + (i % 24) * 20);
            routes.put(spaces.get(i).id(), row);
        }
        return routes;
    }
    /** Adds walking distances to each served destination. 中文：为各区服务的目的地生成步行距离。 */
    private static AirportLayout make(String id, String name, List<Terminal> terminals, List<Zone> zones, List<Gate> gates,
                                      List<Space> spaces, Map<String, Map<String, Integer>> driving,
                                      Map<String, MapNode> shapes, List<List<Point>> roads) {
        Map<String, Map<String, Integer>> walking = new LinkedHashMap<>();
        for (Space space : spaces) {
            Map<String, Integer> row = new LinkedHashMap<>();
            zones.stream().filter(z -> z.id().equals(space.zoneId())).findFirst().orElseThrow().terminalIds()
                    .forEach(t -> row.put(t, 100 + Math.abs(space.number().hashCode() % 20) * 10));
            walking.put(space.id(), row);
        }
        return new AirportLayout(id, name, terminals, zones, gates, spaces, walking, driving, shapes, roads);
    }
    /** Converts HTML canvas coordinates to normalized values. 中文：把 HTML 画布坐标转换为标准化值。 */
    private static Point point(double x, double y) { return new Point(x / 1200, y / 650); }
    /** Stores an HTML-shaped polygon. 中文：保存 HTML 样式的多边形。 */
    private static MapNode polygon(double x, double y, double... points) {
        List<Point> outline = new ArrayList<>();
        for (int i = 0; i < points.length; i += 2) outline.add(point(points[i], points[i+1]));
        return new MapNode(outline, point(x,y));
    }
}

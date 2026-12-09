/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Immutable airport reference data shared by services, devices and the native view.
 * 中文：业务、设备和原生界面共用的不可变机场资料；不依赖 Swing、JDBC 或模拟器。
 */
public final class AirportLayout implements java.io.Serializable {
    private static final long serialVersionUID = 1L;
    /** A named destination. 中文：有稳定编号的航站楼或大厅目的地。 */
    public record Terminal(String id, String name) implements java.io.Serializable { }
    /** A configured zone, including zones with no spaces yet. 中文：配置的停车区，允许暂时没有车位。 */
    public record Zone(String id, String name, List<String> terminalIds) implements java.io.Serializable {
        /** Copies served destinations. 中文：复制服务目的地列表。 */
        public Zone { terminalIds = List.copyOf(terminalIds); }
    }
    /** Gate direction controls entry and exit choices. 中文：闸口方向决定能否用于入场或出场。 */
    public enum GateType { ENTRY, EXIT, BOTH }
    /** One named access gate. 中文：一个具备名称和方向的出入闸口。 */
    public record Gate(String id, String name, GateType type) implements java.io.Serializable {
        /** Checks entry permission. 中文：检查是否允许入场。 */
        public boolean entryAllowed() { return type != GateType.EXIT; }
        /** Checks exit permission. 中文：检查是否允许出场。 */
        public boolean exitAllowed() { return type != GateType.ENTRY; }
    }
    /** Explicit location and independent special attributes. 中文：明确的车位位置及相互独立的特殊属性。 */
    public record Space(String id, String zoneId, String aisleCode, String number,
                        ParkingSpaceCategory category, boolean longStay, boolean accessible, boolean charging) implements java.io.Serializable {
        /** Creates an initially free operational record. 中文：创建初始空闲的运行车位记录。 */
        public ParkingSpace initialState() {
            return new ParkingSpace(id, zoneId, id, category, accessible, charging, true, ParkingSpaceStatus.FREE, null);
        }
    }
    /** Normalized display point, unrelated to physical distance. 中文：标准化显示坐标，与实际业务距离无关。 */
    public record Point(double x, double y) implements java.io.Serializable {
        /** Rejects unusable display coordinates. 中文：拒绝不可用的显示坐标。 */
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || x > 1 || y < 0 || y > 1)
                throw new IllegalArgumentException("Map coordinates must be between zero and one.");
        }
    }
    /** Optional display outline and label anchor. 中文：可选的显示轮廓及文字锚点。 */
    public record MapNode(List<Point> outline, Point label) implements java.io.Serializable {
        /** Makes the shape immutable. 中文：复制轮廓使展示形状不可变。 */
        public MapNode { outline = List.copyOf(outline); Objects.requireNonNull(label); }
    }

    private final String id;
    private final String name;
    private final List<Terminal> terminals;
    private final List<Zone> zones;
    private final List<Gate> gates;
    private final List<Space> spaces;
    private final Map<String, Space> bySpace;
    private final Map<String, Map<String, Integer>> terminalDistances;
    private final Map<String, Map<String, Integer>> gateDistances;
    private final Map<String, MapNode> geometry;
    private final List<List<Point>> roads;
    private final int longestRoute;

    /** Validates a complete detached layout before it enters the running application.
     * 中文：在布局进入运行程序前校验完整的独立资料及引用关系。
     */
    public AirportLayout(String id, String name, List<Terminal> terminals, List<Zone> zones, List<Gate> gates,
                         List<Space> spaces, Map<String, Map<String, Integer>> terminalDistances,
                         Map<String, Map<String, Integer>> gateDistances, Map<String, MapNode> geometry, List<List<Point>> roads) {
        this.id = required(id); this.name = required(name);
        this.terminals = List.copyOf(terminals); this.zones = List.copyOf(zones);
        this.gates = List.copyOf(gates); this.spaces = List.copyOf(spaces);
        unique(terminals.stream().map(Terminal::id).toList());
        unique(zones.stream().map(Zone::id).toList());
        unique(gates.stream().map(Gate::id).toList());
        unique(spaces.stream().map(Space::id).toList());
        var terminalIds = terminals.stream().map(Terminal::id).collect(Collectors.toSet());
        var zoneIds = zones.stream().map(Zone::id).collect(Collectors.toSet());
        var gateIds = gates.stream().map(Gate::id).collect(Collectors.toSet());
        for (Terminal terminal : terminals) required(terminal.name());
        for (Gate gate : gates) { required(gate.name()); Objects.requireNonNull(gate.type()); }
        for (Zone zone : zones) {
            required(zone.name());
            if (!terminalIds.containsAll(zone.terminalIds())) throw new IllegalArgumentException("Unknown zone destination.");
        }
        for (Space space : spaces) {
            if (!zoneIds.contains(space.zoneId())) throw new IllegalArgumentException("Unknown space zone.");
            required(space.aisleCode()); required(space.number()); Objects.requireNonNull(space.category());
        }
        if (spaces.stream().map(s -> List.of(s.zoneId(), s.aisleCode(), s.number())).distinct().count() != spaces.size())
            throw new IllegalArgumentException("Duplicate space location.");
        this.bySpace = spaces.stream().collect(Collectors.toUnmodifiableMap(Space::id, Function.identity()));
        this.terminalDistances = copyDistances(terminalDistances, terminalIds);
        this.gateDistances = copyDistances(gateDistances, gateIds);
        for (Space space : spaces) {
            var routes = this.gateDistances.getOrDefault(space.id(), Map.of());
            if (gates.stream().noneMatch(g -> g.entryAllowed() && routes.containsKey(g.id()))
                    || gates.stream().noneMatch(g -> g.exitAllowed() && routes.containsKey(g.id())))
                throw new IllegalArgumentException("Every space needs an entry and an exit route.");
            var destinations = zones.stream().filter(z -> z.id().equals(space.zoneId())).findFirst().orElseThrow().terminalIds();
            if (!this.terminalDistances.getOrDefault(space.id(), Map.of()).keySet().containsAll(destinations))
                throw new IllegalArgumentException("Missing walking distance to a served terminal.");
        }
        this.geometry = Map.copyOf(geometry);
        for (String key : geometry.keySet()) {
            if (terminals.stream().noneMatch(t -> key.equals("terminal:" + t.id()))
                    && zones.stream().noneMatch(z -> key.equals("zone:" + z.id()))
                    && gates.stream().noneMatch(g -> key.equals("gate:" + g.id())))
                throw new IllegalArgumentException("Unknown map node.");
        }
        this.roads = roads.stream().map(List::copyOf).toList();
        this.longestRoute = Math.max(1, this.gateDistances.values().stream().flatMap(m -> m.values().stream())
                .mapToInt(Integer::intValue).max().orElse(1));
    }

    /** Copies distances and rejects dangling references. 中文：复制距离并拒绝无效引用。 */
    private Map<String, Map<String, Integer>> copyDistances(Map<String, Map<String, Integer>> input, java.util.Set<String> targets) {
        Map<String, Map<String, Integer>> copy = new LinkedHashMap<>();
        input.forEach((space, distances) -> {
            if (!bySpace.containsKey(space) || !targets.containsAll(distances.keySet())
                    || distances.values().stream().anyMatch(value -> value == null || value <= 0))
                throw new IllegalArgumentException("Invalid distance or reference.");
            copy.put(space, Map.copyOf(distances));
        });
        return Map.copyOf(copy);
    }
    /** Validates a nonempty business value. 中文：校验非空业务值。 */
    private static String required(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("A name or identifier is missing.");
        return value;
    }
    /** Checks stable identifiers for uniqueness. 中文：检查稳定编号的唯一性。 */
    private static void unique(List<String> ids) {
        ids.forEach(AirportLayout::required);
        if (ids.stream().distinct().count() != ids.size()) throw new IllegalArgumentException("Duplicate identifier.");
    }
    /** Returns airport identity. 中文：返回机场编号。 */
    public String id() { return id; }
    /** Returns the configured display name. 中文：返回配置的机场名称。 */
    public String name() { return name; }
    /** Returns configured destinations. 中文：返回配置的目的地。 */
    public List<Terminal> terminals() { return terminals; }
    /** Returns all configured zones. 中文：返回所有已配置分区。 */
    public List<Zone> zones() { return zones; }
    /** Returns access gates and directions. 中文：返回闸口及其方向。 */
    public List<Gate> gates() { return gates; }
    /** Returns explicit space definitions. 中文：返回明确的车位定义。 */
    public List<Space> spaces() { return spaces; }
    /** Looks up location without parsing its identifier. 中文：直接按编号查位置，不解析编号格式。 */
    public Space space(String id) { return bySpace.get(id); }
    /** Returns walking distances in metres. 中文：返回以米计的步行距离。 */
    public Map<String, Map<String, Integer>> terminalDistances() { return terminalDistances; }
    /** Returns driving distances in metres. 中文：返回以米计的行驶距离。 */
    public Map<String, Map<String, Integer>> gateDistances() { return gateDistances; }
    /** Returns optional presentation shapes. 中文：返回可选展示形状。 */
    public Map<String, MapNode> geometry() { return geometry; }
    /** Returns optional presentation roads. 中文：返回可选展示道路。 */
    public List<List<Point>> roads() { return roads; }
    /** Creates initial operational records. 中文：生成初始运行车位记录。 */
    public List<ParkingSpace> initialSpaces() { return spaces.stream().map(Space::initialState).toList(); }
    /** Returns legal gates reaching a space. 中文：返回能到达该车位且方向正确的闸口。 */
    public List<Gate> gatesFor(String spaceId, boolean entry) {
        var routes = gateDistances.getOrDefault(spaceId, Map.of());
        return gates.stream().filter(g -> (entry ? g.entryAllowed() : g.exitAllowed()) && routes.containsKey(g.id())).toList();
    }
    /** Checks a direction and physical route. 中文：检查闸口方向及实际路线。 */
    public boolean reachable(String gateId, String spaceId, boolean entry) {
        return gatesFor(spaceId, entry).stream().anyMatch(g -> g.id().equals(gateId));
    }
    /** Scales physical distance to the configured longest route time. 中文：按业务距离换算预计行驶分钟数。 */
    public int travelMinutes(String gateId, String spaceId, int longestMinutes) {
        Integer distance = gateDistances.getOrDefault(spaceId, Map.of()).get(gateId);
        if (distance == null) throw new IllegalArgumentException("No route for the selected gate and space.");
        return Math.max(1, (int) Math.ceil(longestMinutes * distance / (double) longestRoute));
    }
}

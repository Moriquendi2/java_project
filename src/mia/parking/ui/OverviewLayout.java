/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.FontMetrics;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.AirportLayout.*;

/** Deterministic presentation-only topology; roads and cars share its ports and polylines.
 * 中文：确定性的纯展示拓扑；道路与车辆共用端点和折线，不参与业务距离计算。
 */
final class OverviewLayout {
    /** One terminal and its reserved card. 中文：航站楼与预留卡片。 */
    record TerminalNode(Terminal terminal, Rectangle2D.Double bounds) { }
    /** Separate zones for text, occupancy, parking badge and roadside equipment.
     * 中文：为文字、容量、停车标志和路侧设备分别预留空间。
     */
    record ZoneNode(Zone zone, Rectangle2D.Double bounds, Rectangle2D.Double name,
                    Rectangle2D.Double metrics, Rectangle2D.Double progress,
                    Rectangle2D.Double badge, Point2D.Double roadPort, Point2D.Double entrance,
                    Point2D.Double sensor, Point2D.Double camera, String spaceId) { }
    /** One barrier with independent camera and two-line name area. 中文：闸机、独立摄像头及两行名称区。 */
    record GateNode(Gate gate, Point2D.Double center, Point2D.Double camera, Rectangle2D.Double name) { }
    /** A real zone-to-terminal relation, routed above the zone cards. 中文：在分区卡片上方布线的真实服务关系。 */
    record Connection(String terminalId, String zoneId, List<Point2D> points) { }

    final double width, height, roadY;
    final Map<String, TerminalNode> terminals = new LinkedHashMap<>();
    final Map<String, ZoneNode> zones = new LinkedHashMap<>();
    final Map<String, GateNode> gates = new LinkedHashMap<>();
    final List<Connection> connections = new ArrayList<>();
    final List<List<Point2D>> roads = new ArrayList<>();

    /** Allocates horizontal bands from actual counts, without interpreting airport identifiers.
     * 中文：按实际数量划分水平层级，不解释机场名称或编号。
     */
    OverviewLayout(AirportLayout airport) {
        width = Math.max(1000, 80 + Math.max(airport.zones().size() * 270,
                Math.max(airport.terminals().size() * 174, airport.gates().size() * 206)));
        Map<String, Integer> terminalOrder = new LinkedHashMap<>();
        for (int i = 0; i < airport.terminals().size(); i++) terminalOrder.put(airport.terminals().get(i).id(), i);
        List<Zone> ordered = new ArrayList<>(airport.zones());
        ordered.sort(Comparator.comparingDouble(zone -> zone.terminalIds().stream()
                .mapToInt(terminalOrder::get).average().orElse(airport.terminals().size())));
        int relations = ordered.stream().mapToInt(zone -> zone.terminalIds().size()).sum();
        double zoneTop = 212 + Math.max(0, relations - 1) * 8;
        roadY = zoneTop + 256;
        height = roadY + 186;
        Map<String, String> firstSpaces = new LinkedHashMap<>();
        airport.spaces().forEach(space -> firstSpaces.putIfAbsent(space.zoneId(), space.id()));
        for (int i = 0; i < ordered.size(); i++) {
            Zone zone = ordered.get(i);
            double x = column(i, ordered.size());
            zones.put(zone.id(), new ZoneNode(zone, box(x - 116, zoneTop, 232, 156),
                    box(x - 98, zoneTop + 16, 196, 44), box(x - 98, zoneTop + 68, 196, 20),
                    box(x - 98, zoneTop + 100, 196, 6), box(x - 18, zoneTop + 136, 36, 42),
                    point(x, zoneTop + 178), point(x, zoneTop + 198), point(x - 46, zoneTop + 212),
                    point(x + 46, zoneTop + 212), firstSpaces.get(zone.id())));
        }
        placeTerminals(airport.terminals());
        connectTerminals();
        roads.add(List.of(point(40, roadY), point(width - 40, roadY)));
        for (ZoneNode zone : zones.values()) roads.add(List.of(zone.roadPort(), point(zone.roadPort().x, roadY)));
        for (int i = 0; i < airport.gates().size(); i++) {
            Gate gate = airport.gates().get(i);
            double x = column(i, airport.gates().size()), y = roadY + 72;
            gates.put(gate.id(), new GateNode(gate, point(x, y), point(x - 52, y), box(x - 90, y + 30, 180, 38)));
            roads.add(List.of(point(x, roadY), point(x, y)));
        }
    }

    /** Places shared terminals near served zones, then resolves horizontal collisions in stable order.
     * 中文：共享航站楼靠近服务分区，再按稳定顺序消除水平碰撞。
     */
    private void placeTerminals(List<Terminal> source) {
        double[] desired = new double[source.size()];
        for (int i = 0; i < source.size(); i++) {
            String id = source.get(i).id();
            desired[i] = zones.values().stream().filter(zone -> zone.zone().terminalIds().contains(id))
                    .mapToDouble(zone -> zone.bounds().getCenterX()).average().orElse(column(i, source.size()));
        }
        double[] placed = desired.clone();
        for (int i = 0; i < source.size(); i++) {
            int before = 0, equal = 0;
            for (int j = 0; j < source.size(); j++) if (Math.abs(desired[j] - desired[i]) < .01) {
                equal++; if (j < i) before++;
            }
            placed[i] += (before - (equal - 1) / 2.0) * 174;
            placed[i] = Math.max(117, Math.min(width - 117, placed[i]));
            if (i > 0) placed[i] = Math.max(placed[i], placed[i - 1] + 174);
        }
        if (!source.isEmpty()) placed[source.size() - 1] = Math.min(width - 117, placed[source.size() - 1]);
        for (int i = source.size() - 2; i >= 0; i--) placed[i] = Math.min(placed[i], placed[i + 1] - 174);
        for (int i = 0; i < source.size(); i++) terminals.put(source.get(i).id(),
                new TerminalNode(source.get(i), box(placed[i] - 77, 78, 154, 84)));
    }

    /** Assigns distinct edge ports and horizontal tracks entirely within the connector band.
     * 中文：分配独立连接端口和水平轨道，所有连线均位于关联通道层。
     */
    private void connectTerminals() {
        int track = 0;
        for (TerminalNode terminal : terminals.values()) {
            List<ZoneNode> served = zones.values().stream()
                    .filter(zone -> zone.zone().terminalIds().contains(terminal.terminal().id())).toList();
            for (int i = 0; i < served.size(); i++) {
                ZoneNode zone = served.get(i);
                List<String> destinations = zone.zone().terminalIds();
                double tx = terminal.bounds().x + (i + 1.0) * terminal.bounds().width / (served.size() + 1);
                double zx = zone.bounds().x + (destinations.indexOf(terminal.terminal().id()) + 1.0)
                        * zone.bounds().width / (destinations.size() + 1);
                double y = 184 + track++ * 8;
                connections.add(new Connection(terminal.terminal().id(), zone.zone().id(),
                        List.of(point(tx, 162), point(tx, y), point(zx, y), point(zx, zone.bounds().y))));
            }
        }
    }

    /** Returns the exact gate-to-zone road centreline, reused by animation in either direction.
     * 中文：返回闸口至分区的实际道路中心折线，入场与出场动画共同使用。
     */
    List<Point2D> route(String gateId, String zoneId) {
        GateNode gate = gates.get(gateId); ZoneNode zone = zones.get(zoneId);
        if (gate == null || zone == null) return List.of();
        return List.of(gate.center(), point(gate.center().x, roadY),
                point(zone.entrance().x, roadY), zone.entrance());
    }

    /** Wraps measured text into at most two lines, retaining whole words where possible.
     * 中文：按字体实际宽度排为最多两行，尽量在完整单词之间换行。
     */
    static List<String> lines(String value, FontMetrics font, int width) {
        String rest = value.strip();
        if (font.stringWidth(rest) <= width) return List.of(rest);
        int end = 0;
        while (end < rest.length()) {
            int next = rest.offsetByCodePoints(end, 1);
            if (font.stringWidth(rest.substring(0, next)) > width) break;
            end = next;
        }
        if (end == 0) return List.of(ellipsis(rest, font, width));
        int word = rest.lastIndexOf(' ', end);
        if (word > end / 2) end = word;
        return List.of(rest.substring(0, end).strip(), ellipsis(rest.substring(end).strip(), font, width));
    }

    /** Fits a single line without splitting surrogate pairs. 中文：单行省略时不截断 Unicode 代理对。 */
    static String ellipsis(String value, FontMetrics font, int width) {
        if (font.stringWidth(value) <= width) return value;
        int end = value.length();
        while (end > 0 && font.stringWidth(value.substring(0, end) + "…") > width)
            end = value.offsetByCodePoints(end, -1);
        return font.stringWidth("…") <= width ? value.substring(0, end) + "…" : "";
    }

    /** Spreads nodes over the inner canvas. 中文：在画布内侧等距分布节点。 */
    private double column(int index, int count) { return 40 + (index + .5) * (width - 80) / Math.max(1, count); }
    /** Creates a presentation point. 中文：创建展示坐标。 */
    private static Point2D.Double point(double x, double y) { return new Point2D.Double(x, y); }
    /** Creates a reserved presentation rectangle. 中文：创建预留展示矩形。 */
    private static Rectangle2D.Double box(double x, double y, double w, double h) { return new Rectangle2D.Double(x, y, w, h); }
}

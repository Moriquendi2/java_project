/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import mia.parking.core.domain.OccupancyPoint;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingStatistics;

/** Demonstration reporting over this run's actual sessions, not database history.
 * 中文：根据本次运行的真实会话计算演示统计，不代表数据库历史统计。
 */
final class RuntimeStatistics {
    /** Prevents utility construction. 中文：禁止创建统计工具实例。 */
    private RuntimeStatistics() { }

    /** Clips stay intervals into hourly buckets; dates use the machine's local zone.
     * 中文：按小时截取停车区间，日期使用运行环境本地时区；查询采用左闭右开区间。
     */
    static ParkingStatistics calculate(Instant from, Instant to, Instant now,
                                       List<ParkingSpace> spaces, List<ParkingSession> sessions) {
        if (from == null || to == null || !from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(366)) > 0) {
            throw new IllegalArgumentException("Select an increasing range of at most 366 days.");
        }
        Map<String, ParkingSpace> byId = spaces.stream().collect(Collectors.toMap(ParkingSpace::id, Function.identity()));
        Map<String, Long> capacities = spaces.stream().collect(Collectors.groupingBy(ParkingSpace::zoneId, Collectors.counting()));
        List<OccupancyPoint> series = new ArrayList<>();
        double occupiedNanos = 0;
        for (Instant start = from; start.isBefore(to);) {
            Instant end = start.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
            if (end.isAfter(to)) end = to;
            Map<String, Double> totals = new LinkedHashMap<>();
            for (ParkingSession session : sessions) {
                for (var stay : session.stays()) {
                    ParkingSpace space = byId.get(stay.spaceId());
                    if (space == null) continue;
                    Instant stop = stay.leftAt() == null ? now : stay.leftAt();
                    long overlap = overlapNanos(start, end, stay.parkedAt(), stop);
                    totals.merge(space.zoneId(), (double) overlap, Double::sum);
                }
            }
            double used = totals.values().stream().mapToDouble(Double::doubleValue).sum();
            occupiedNanos += used;
            double nanos = Duration.between(start, end).toNanos();
            Map<String, Double> rates = new LinkedHashMap<>();
            capacities.forEach((zone, capacity) -> rates.put(zone, totals.getOrDefault(zone, 0.0) * 100 / (nanos * capacity)));
            series.add(new OccupancyPoint(start, end, spaces.isEmpty() ? 0 : used * 100 / (nanos * spaces.size()), rates));
            start = end;
        }
        Map<String, Integer> visits = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Integer>> daily = new LinkedHashMap<>();
        for (ParkingSession session : sessions) {
            if (!inside(session.enteredAt(), from, to)) continue;
            String terminal = session.entry().terminalId() == null || session.entry().terminalId().isBlank()
                    ? "—" : session.entry().terminalId();
            visits.merge(terminal, 1, Integer::sum);
            daily.computeIfAbsent(session.enteredAt().atZone(ZoneId.systemDefault()).toLocalDate(), day -> new LinkedHashMap<>())
                    .merge(terminal, 1, Integer::sum);
        }
        int completed = (int) sessions.stream().filter(session -> inside(session.exitedAt(), from, to)).count();
        Duration entry = average(sessions.stream().filter(session -> inside(session.parkedAt(), from, to))
                .map(session -> Duration.between(session.enteredAt(), session.parkedAt())).toList());
        Duration exit = average(sessions.stream().filter(session -> inside(session.exitedAt(), from, to)
                        && session.leftSpaceAt() != null)
                .map(session -> Duration.between(session.leftSpaceAt(), session.exitedAt())).toList());
        double average = spaces.isEmpty() ? 0 : occupiedNanos * 100 / (Duration.between(from, to).toNanos() * (double) spaces.size());
        return new ParkingStatistics(from, to, completed, average, visits, entry, exit, series, daily);
    }

    /** Returns intersection length. 中文：返回两个左闭右开时间区间的交集纳秒数。 */
    private static long overlapNanos(Instant from, Instant to, Instant start, Instant stop) {
        Instant left = from.isAfter(start) ? from : start;
        Instant right = to.isBefore(stop) ? to : stop;
        return left.isBefore(right) ? Duration.between(left, right).toNanos() : 0;
    }

    /** Checks membership in a reporting range. 中文：检查时刻是否在查询区间内。 */
    private static boolean inside(Instant value, Instant from, Instant to) {
        return value != null && !value.isBefore(from) && value.isBefore(to);
    }

    /** Averages completed travel intervals. 中文：计算已完成通行区间的平均值。 */
    private static Duration average(List<Duration> values) {
        return values.isEmpty() ? Duration.ZERO : Duration.ofMillis((long) values.stream()
                .mapToLong(Duration::toMillis).average().orElse(0));
    }
}

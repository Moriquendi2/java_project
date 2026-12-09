/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import static mia.parking.infrastructure.persistence.JdbcQueries.instant;
import static mia.parking.infrastructure.persistence.JdbcQueries.select;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import mia.parking.core.domain.OccupancyPoint;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mia.parking.core.domain.ParkingStatistics;

/** Historical reports over half-open UTC ranges. Occupancy uses installed capacity. */
public final class JdbcParkingReports {
    public record Occupancy(Instant from, Instant to, String zoneId, double percent) { }
    public record TerminalVisits(LocalDate periodStart, String terminalId, int visits) { }
    private record TripTimes(int completed, long entryMicros, long exitMicros) { }
    private record Stay(String zone, Instant from, Instant to) { }

    private final JdbcParkingRepository repository;

    JdbcParkingReports(JdbcParkingRepository repository) {
        this.repository = repository;
    }

    static ParkingStatistics summary(Connection connection, Instant from, Instant to, Instant now) throws SQLException {
        checkRange(from, to);
        TripTimes travel = select(connection, """
                WITH visits AS (
                    SELECT session_id, entered_at, exited_at FROM PARKING_SESSION
                    WHERE exited_at >= ? AND exited_at < ?
                ), stay_times AS (
                    SELECT s.session_id, MIN(s.parked_at) AS first_parked, MAX(s.vacated_at) AS last_vacated
                    FROM visits v JOIN SPACE_STAY s USING (session_id) GROUP BY s.session_id
                )
                SELECT COUNT(*),
                       AVG(CASE WHEN first_parked >= entered_at
                           THEN TIMESTAMPDIFF(MICROSECOND, entered_at, first_parked) END),
                       AVG(CASE WHEN last_vacated <= exited_at
                           THEN TIMESTAMPDIFF(MICROSECOND, last_vacated, exited_at) END)
                FROM visits LEFT JOIN stay_times USING (session_id)
                """, row -> new TripTimes(row.getInt(1), row.getLong(2), row.getLong(3)), from, to).getFirst();
        Map<String, Integer> visits = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Integer>> daily = new LinkedHashMap<>();
        for (var entry : select(connection, """
                SELECT destination_terminal_id, entered_at FROM PARKING_SESSION
                WHERE entered_at >= ? AND entered_at < ?
                """, row -> Map.entry(row.getString(1), instant(row, "entered_at")), from, to)) {
            visits.merge(entry.getKey(), 1, Integer::sum);
            daily.computeIfAbsent(entry.getValue().atZone(ZoneId.systemDefault()).toLocalDate(),
                    day -> new LinkedHashMap<>()).merge(entry.getKey(), 1, Integer::sum);
        }
        List<Occupancy> hours = hourly(connection, from, to, now);
        List<OccupancyPoint> series = new ArrayList<>();
        Map<String, Double> zones = new LinkedHashMap<>();
        Occupancy airport = null;
        double weightedPercent = 0;
        for (Occupancy hour : hours) {
            if (hour.zoneId() == null) {
                if (airport != null) {
                    series.add(new OccupancyPoint(airport.from(), airport.to(), airport.percent(), zones));
                    zones.clear();
                }
                airport = hour;
                weightedPercent += hour.percent() * ChronoUnit.MICROS.between(hour.from(), hour.to());
            } else {
                zones.put(hour.zoneId(), hour.percent());
            }
        }
        if (airport != null) {
            series.add(new OccupancyPoint(airport.from(), airport.to(), airport.percent(), zones));
        }
        return new ParkingStatistics(from, to, travel.completed(),
                weightedPercent / ChronoUnit.MICROS.between(from, to), visits,
                Duration.of(travel.entryMicros(), ChronoUnit.MICROS),
                Duration.of(travel.exitMicros(), ChronoUnit.MICROS), series, daily);
    }

    /** Each hour contains an airport-wide row (null zone ID) and one row per zone. */
    public List<Occupancy> hourlyOccupancy(Instant from, Instant to) {
        checkRange(from, to);
        return repository.inTransaction(() -> repository.query(
                connection -> hourly(connection, from, to, repository.currentTime())));
    }

    private static List<Occupancy> hourly(Connection connection, Instant from, Instant to, Instant now)
            throws SQLException {
        Map<String, Long> capacities = new LinkedHashMap<>();
        select(connection, """
                SELECT z.zone_id, COUNT(s.space_id) FROM PARKING_ZONE z
                LEFT JOIN PARKING_SPACE s USING (zone_id) GROUP BY z.zone_id ORDER BY z.zone_id
                """, row -> Map.entry(row.getString(1), row.getLong(2)))
                .forEach(entry -> capacities.put(entry.getKey(), entry.getValue()));
        long totalCapacity = capacities.values().stream().mapToLong(Long::longValue).sum();
        Map<Instant, Map<String, Double>> occupied = new LinkedHashMap<>();
        List<Stay> stays = select(connection, """
                SELECT p.zone_id, GREATEST(s.parked_at, ?) AS starts,
                       LEAST(COALESCE(s.vacated_at, ?), ?) AS ends
                FROM SPACE_STAY s JOIN PARKING_SPACE p ON p.space_id = s.actual_space_id
                WHERE s.parked_at < ? AND (s.vacated_at IS NULL OR s.vacated_at > ?)
                """, row -> new Stay(row.getString(1), instant(row, "starts"), instant(row, "ends")),
                from, now, to, to, from);
        for (Stay stay : stays) {
            for (Instant start = stay.from(); start.isBefore(stay.to()); ) {
                Instant hour = start.truncatedTo(ChronoUnit.HOURS);
                Instant end = earlier(hour.plus(1, ChronoUnit.HOURS), stay.to());
                occupied.computeIfAbsent(hour, ignored -> new LinkedHashMap<>())
                        .merge(stay.zone(), (double) ChronoUnit.MICROS.between(start, end), Double::sum);
                start = end;
            }
        }
        List<Occupancy> result = new ArrayList<>();
        for (Instant start = from; start.isBefore(to); ) {
            Instant hour = start.truncatedTo(ChronoUnit.HOURS);
            Instant end = earlier(hour.plus(1, ChronoUnit.HOURS), to);
            Map<String, Double> minutes = occupied.getOrDefault(hour, Map.of());
            double total = minutes.values().stream().mapToDouble(Double::doubleValue).sum();
            result.add(new Occupancy(start, end, null, percent(total, totalCapacity, start, end)));
            for (var zone : capacities.entrySet()) {
                result.add(new Occupancy(start, end, zone.getKey(),
                        percent(minutes.getOrDefault(zone.getKey(), 0.0), zone.getValue(), start, end)));
            }
            start = end;
        }
        return result;
    }

    public List<TerminalVisits> terminalVisits(Instant from, Instant to, boolean monthly) {
        checkRange(from, to);
        String period = monthly ? "CAST(DATE_FORMAT(entered_at, '%Y-%m-01') AS DATE)" : "DATE(entered_at)";
        return repository.query(connection -> select(connection, """
                SELECT %s AS period_start, destination_terminal_id, COUNT(*) AS visits
                FROM PARKING_SESSION WHERE entered_at >= ? AND entered_at < ?
                GROUP BY period_start, destination_terminal_id ORDER BY period_start, destination_terminal_id
                """.formatted(period), row -> new TerminalVisits(row.getObject(1, LocalDate.class),
                row.getString(2), row.getInt(3)), from, to));
    }

    private static void checkRange(Instant from, Instant to) {
        if (from == null || to == null || ChronoUnit.MICROS.between(from, to) <= 0
                || Duration.between(from, to).compareTo(Duration.ofDays(366)) > 0) {
            throw new IllegalArgumentException("A positive report interval is required.");
        }
    }

    private static double percent(double occupiedMicros, long spaces, Instant from, Instant to) {
        return spaces == 0 ? 0 : occupiedMicros * 100.0 / spaces / ChronoUnit.MICROS.between(from, to);
    }

    private static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }
}

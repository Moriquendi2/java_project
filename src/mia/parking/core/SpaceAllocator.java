/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import mia.parking.core.domain.*;

/** Deterministic allocation rules independent of persistence, devices and Swing.
 * 中文：与持久化、设备及 Swing 无关的确定性车位分配规则。
 */
final class SpaceAllocator {
    /** Chooses one qualified free space; the service reserves it under its lock.
     * 中文：选出符合资格的空位，由服务在锁内完成预留。
     */
    Optional<ParkingSpace> choose(AirportLayout layout, List<ParkingSpace> spaces,
                                   List<ZoneSnapshot> zones, EntryRequest request, FlightInfo flight, Instant now) {
        Set<String> closed = zones.stream().filter(z -> z.totalSpaces() > 0
                && z.occupiedSpaces() * 100L >= z.totalSpaces() * 90L).map(ZoneSnapshot::zoneId)
                .collect(Collectors.toSet());
        boolean longStay = request.expectedDuration() != null
                && request.expectedDuration().compareTo(Duration.ofDays(3)) > 0;
        boolean hasLongStay = layout.spaces().stream().anyMatch(AirportLayout.Space::longStay);
        List<ParkingSpace> eligible = spaces.stream()
                .filter(s -> s.enabled() && s.status() == ParkingSpaceStatus.FREE && s.assignedPlate() == null)
                .filter(s -> !closed.contains(s.zoneId()) && layout.reachable(request.entryGateId(), s.id(), true))
                .filter(s -> request.accessibleSpaceRequired() == s.accessible())
                .filter(s -> !request.chargingSpaceRequired() || s.charging())
                .filter(s -> permitted(request, s))
                .filter(s -> !longStay || !hasLongStay || layout.space(s.id()).longStay()).toList();
        Map<String, Integer> order = new HashMap<>();
        for (int i = 0; i < spaces.size(); i++) order.put(spaces.get(i).id(), i);
        Map<String, Integer> adjacent = adjacencyPenalties(spaces, layout);
        boolean timedFlight = flight != null && flight.scheduledAt() != null;
        Comparator<ParkingSpace> ranking = Comparator
                .comparingInt((ParkingSpace s) -> categoryRank(request, s))
                .thenComparingInt(s -> s.zoneId().equals(request.preferredZoneId()) ? 0 : 1)
                .thenComparingInt(s -> serves(layout, s, request.terminalId()) ? 0 : 1)
                .thenComparingInt(s -> longStay == layout.space(s.id()).longStay() ? 0 : 1)
                .thenComparingInt(s -> request.chargingSpaceRequired() || !s.charging() ? 0 : 1)
                .thenComparingInt(s -> timedFlight ? walkingRank(layout, s, request, flight, now)
                        : adjacent.getOrDefault(key(layout.space(s.id())), 0))
                .thenComparingInt(s -> timedFlight ? adjacent.getOrDefault(key(layout.space(s.id())), 0)
                        : walkingRank(layout, s, request, flight, now))
                .thenComparingInt(s -> layout.gateDistances().get(s.id()).get(request.entryGateId()))
                .thenComparingInt(s -> order.get(s.id()));
        return eligible.stream().min(ranking);
    }

    /** Enforces exclusive reserved categories and vehicle sizes.
     * 中文：检查专用车位资格和车型限制。
     */
    static boolean permitted(EntryRequest request, ParkingSpace space) {
        ParkingSpaceCategory category = space.category();
        if (request.userCategory() == UserCategory.PROFESSIONAL_TRANSPORT)
            return category == ParkingSpaceCategory.PROFESSIONAL_TRANSPORT || category == ParkingSpaceCategory.COMMERCIAL;
        if (Set.of("MOTORCYCLE", "MOTORBIKE", "BIKE").contains(request.vehicleType()))
            return category == ParkingSpaceCategory.MOTORCYCLE;
        if (Set.of("COMMERCIAL", "VAN", "MINIBUS", "BUS", "TRUCK", "UTILITY").contains(request.vehicleType()))
            return category == ParkingSpaceCategory.COMMERCIAL;
        if (!Set.of("CAR", "SUV", "ELECTRIC", "AUTO").contains(request.vehicleType())) return false;
        return category == ParkingSpaceCategory.GENERAL
                || request.userCategory() == UserCategory.AIRPORT_EMPLOYEE && category == ParkingSpaceCategory.EMPLOYEE_RESERVED
                || request.userCategory() == UserCategory.AIRLINE_STAFF && category == ParkingSpaceCategory.AIRLINE_RESERVED;
    }

    /** Prioritizes eligible staff/professional spaces. 中文：优先使用符合资格的员工或运输专用位。 */
    private int categoryRank(EntryRequest request, ParkingSpace space) {
        return switch (request.userCategory()) {
            case AIRPORT_EMPLOYEE -> space.category() == ParkingSpaceCategory.EMPLOYEE_RESERVED ? 0 : 1;
            case AIRLINE_STAFF -> space.category() == ParkingSpaceCategory.AIRLINE_RESERVED ? 0 : 1;
            case PROFESSIONAL_TRANSPORT -> space.category() == ParkingSpaceCategory.PROFESSIONAL_TRANSPORT ? 0 : 1;
            default -> 0;
        };
    }

    /** Uses explicit terminal distances rather than interpreting space IDs.
     * 中文：读取明确的航站楼距离，不从车位编号猜测位置。
     */
    private boolean serves(AirportLayout layout, ParkingSpace space, String terminal) {
        return terminal == null || layout.terminalDistances().getOrDefault(space.id(), Map.of()).containsKey(terminal);
    }

    /** Sends imminent departures close, and pickups or early departures farther away.
     * 中文：临近起飞优先近位；接机及提前很久到达的出发用户优先较远车位。
     */
    private int walkingRank(AirportLayout layout, ParkingSpace space, EntryRequest request, FlightInfo flight, Instant now) {
        if (request.terminalId() == null) return 0;
        Integer metres = layout.terminalDistances().getOrDefault(space.id(), Map.of()).get(request.terminalId());
        if (metres == null) return Integer.MAX_VALUE / 4;
        boolean farther = flight != null && (flight.direction() == FlightInfo.Direction.ARRIVAL
                || flight.scheduledAt() != null && flight.scheduledAt().isAfter(now.plus(Duration.ofMinutes(90))));
        return farther ? -metres : metres;
    }

    /** Precomputes nearby allocations in one pass. 中文：单次扫描计算相邻车位的分配惩罚。 */
    private Map<String, Integer> adjacencyPenalties(List<ParkingSpace> spaces, AirportLayout layout) {
        Map<String, Integer> result = new HashMap<>();
        for (ParkingSpace space : spaces) {
            if (space.status() == ParkingSpaceStatus.FREE || space.status() == ParkingSpaceStatus.DISABLED) continue;
            AirportLayout.Space location = layout.space(space.id());
            try {
                int number = Integer.parseInt(location.number());
                for (int offset : new int[]{-2, -1, 1, 2})
                    result.merge(location.zoneId() + "\u0000" + location.aisleCode() + "\u0000" + (number + offset),
                            Math.abs(offset) == 1 ? 2 : 1, Integer::sum);
            } catch (NumberFormatException ignored) { /* Non-numeric positions have no inferred order. */ }
        }
        return result;
    }

    /** Builds a stable adjacency key. 中文：生成稳定的车道位置键。 */
    private String key(AirportLayout.Space location) {
        try { return location.zoneId() + "\u0000" + location.aisleCode() + "\u0000" + Integer.parseInt(location.number()); }
        catch (NumberFormatException ignored) { return ""; }
    }
}

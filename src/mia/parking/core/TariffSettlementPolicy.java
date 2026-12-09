/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiPredicate;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.UserCategory;
import mia.parking.core.port.SettlementPolicy;

/** Prices actual parking intervals and determines the prototype settlement route. */
public final class TariffSettlementPolicy implements SettlementPolicy {
    public enum Unit { HOUR, DAY, WEEK }

    /** A cumulative price for a stay up to the specified number of units. */
    public record Tier(Unit unit, int through, BigDecimal amount) { }
    public record MonthlyCharge(String membershipId, YearMonth period, BigDecimal amount) { }

    private static final long HOUR = 3600;
    private static final long DAY = 24 * HOUR;
    private static final long WEEK = 7 * DAY;
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MISPARKING_FINE = new BigDecimal("75.00");
    private static final BigDecimal ACCESSIBLE_FINE = new BigDecimal("150.00");
    private static final BigDecimal OVERSTAY_FINE = new BigDecimal("100.00");
    private static final Set<String> DIGITAL = Set.of("CARD", "MOBILE", "SUBSCRIPTION");
    private final Map<Unit, TreeMap<Integer, BigDecimal>> rates = new EnumMap<>(Unit.class);
    private final BiPredicate<EntryRequest, Instant> activeMembership;
    private final BigDecimal monthlyTransportFee;
    private final Map<String, MonthlyCharge> monthlyCharges = new LinkedHashMap<>();

    public TariffSettlementPolicy(List<Tier> tiers, BigDecimal monthlyTransportFee,
                                  BiPredicate<EntryRequest, Instant> activeMembership) {
        this.activeMembership = java.util.Objects.requireNonNull(activeMembership);
        this.monthlyTransportFee = java.util.Objects.requireNonNull(monthlyTransportFee);
        if (monthlyTransportFee.signum() < 0 || monthlyTransportFee.scale() > 2) {
            throw new IllegalArgumentException("Invalid monthly transport fee.");
        }
        for (Tier tier : tiers) {
            if (tier.through() <= 0 || tier.amount().signum() < 0 || tier.amount().scale() > 2
                    || rates.computeIfAbsent(tier.unit(), ignored -> new TreeMap<>())
                    .putIfAbsent(tier.through(), tier.amount()) != null) {
                throw new IllegalArgumentException("Invalid or repeated " + tier.unit() + " rate tier.");
            }
        }
        requireCoverage(Unit.HOUR, 24);
        requireCoverage(Unit.DAY, 3);
        requireCoverage(Unit.WEEK, 1);
    }

    private void requireCoverage(Unit unit, int through) {
        var tiers = rates.get(unit);
        if (tiers == null || tiers.lastKey() != through || unit == Unit.WEEK && tiers.size() != 1) {
            throw new IllegalArgumentException(unit + " rates must cover up to " + through + ".");
        }
        BigDecimal previous = ZERO;
        for (BigDecimal price : tiers.values()) {
            if (price.compareTo(previous) < 0) {
                throw new IllegalArgumentException(unit + " prices must be nondecreasing.");
            }
            previous = price;
        }
    }

    @Override public synchronized boolean permitsEntry(EntryRequest entry, Instant at) {
        if (entry.userCategory() == UserCategory.OCCASIONAL) return true;
        if (entry.subscriptionId() == null || !activeMembership.test(entry, at)) return false;
        if (entry.userCategory() == UserCategory.PROFESSIONAL_TRANSPORT) {
            YearMonth period = YearMonth.from(at.atZone(java.time.ZoneOffset.UTC));
            String key = entry.subscriptionId() + ":" + period;
            monthlyCharges.putIfAbsent(key, new MonthlyCharge(entry.subscriptionId(), period, monthlyTransportFee));
        }
        return true;
    }

    public synchronized List<MonthlyCharge> monthlyCharges() {
        return List.copyOf(monthlyCharges.values());
    }

    @Override public String settlementMethod(ParkingSession session, String requested) {
        return switch (session.entry().userCategory()) {
            case OCCASIONAL -> requested == null ? "" : requested.trim().toUpperCase(Locale.ROOT);
            case SUBSCRIBER, AIRLINE_STAFF -> "AUTO_DEBIT";
            case AIRPORT_EMPLOYEE -> "MONTHLY_DEBIT";
            case PROFESSIONAL_TRANSPORT -> session.leftSpaceAt() != null
                    && exceedsPassLimit(session.parkingDurationUntil(session.leftSpaceAt()))
                    ? "AUTO_DEBIT" : "MONTHLY_PASS";
        };
    }

    @Override public SettlementResult settle(ParkingSession session, List<Incident> incidents,
                                               String requested, Instant now) {
        Duration parked = session.parkingDurationUntil(now);
        UserCategory category = session.entry().userCategory();
        boolean transportOverLimit = category == UserCategory.PROFESSIONAL_TRANSPORT
                && exceedsPassLimit(parked);
        BigDecimal fee = category == UserCategory.PROFESSIONAL_TRANSPORT && !transportOverLimit
                ? ZERO : baseFee(parked);
        fee = fee.multiply(switch (category) {
            case SUBSCRIBER -> new BigDecimal("0.80");
            case AIRLINE_STAFF -> new BigDecimal("0.50");
            case AIRPORT_EMPLOYEE -> parked.compareTo(Duration.ofHours(24)) < 0
                    ? new BigDecimal("0.50") : BigDecimal.ONE;
            default -> BigDecimal.ONE;
        }).setScale(2, RoundingMode.HALF_UP);

        BigDecimal fine = ZERO;
        if (incidents.stream().anyMatch(i -> i.type() == Incident.Type.MISPARKING && !i.resolved())) {
            fine = fine.add(MISPARKING_FINE);
        }
        if (incidents.stream().anyMatch(i -> i.type() == Incident.Type.ACCESSIBLE_SPACE_VIOLATION)) {
            fine = fine.add(ACCESSIBLE_FINE);
        }
        if (transportOverLimit || incidents.stream().anyMatch(i -> i.type() == Incident.Type.PARKING_TIMEOUT)) {
            fine = fine.add(OVERSTAY_FINE);
        }
        boolean approved = (DIGITAL.contains(requested == null ? "" : requested) || "AUTO".equals(requested))
                && (category != UserCategory.OCCASIONAL || !"AUTO".equals(requested))
                && permitsEntry(session.entry(), session.enteredAt());
        return new SettlementResult(session.id(), fee, fine, fee.add(fine), approved, approved);
    }

    private static boolean exceedsPassLimit(Duration parked) {
        return parked.compareTo(Duration.ofHours(24)) > 0;
    }

    private BigDecimal baseFee(Duration duration) {
        if (duration.isZero()) {
            return ZERO;
        }
        long seconds = duration.getSeconds();
        long weeks = seconds / WEEK;
        Duration remainder = duration.minusSeconds(weeks * WEEK);
        return price(Unit.WEEK, 1).multiply(BigDecimal.valueOf(weeks)).add(shortStay(remainder));
    }

    private BigDecimal shortStay(Duration remainder) {
        if (remainder.isZero()) {
            return ZERO;
        }
        if (remainder.compareTo(Duration.ofDays(1)) < 0) {
            return price(Unit.HOUR, roundedUp(remainder, HOUR));
        }
        int days = roundedUp(remainder, DAY);
        if (days <= 3) {
            return price(Unit.DAY, days);
        }
        return price(Unit.DAY, 3).add(price(Unit.DAY, 1).multiply(BigDecimal.valueOf(days - 3)))
                .min(price(Unit.WEEK, 1));
    }

    private static int roundedUp(Duration duration, long unit) {
        long seconds = duration.getSeconds();
        return Math.toIntExact(seconds / unit + (seconds % unit != 0 || duration.getNano() != 0 ? 1 : 0));
    }

    private BigDecimal price(Unit unit, int count) {
        return rates.get(unit).ceilingEntry(count).getValue();
    }
}

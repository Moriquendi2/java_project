/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.UserCategory;
import mia.parking.infrastructure.persistence.SiteLayoutImporter;

/** Verifies the configured tariff boundaries, discounts, fines and payment routes. */
public final class TariffChecks {
    private static final Instant START = Instant.parse("2026-12-09T08:00:00Z");

    public static void main(String[] args) {
        var tariff = SiteLayoutImporter.offlineTariff(Path.of("files/mia.xml"));
        var regional = SiteLayoutImporter.offlineTariff(Path.of("files/regional.xml"));
        check(tariff.settle(visit(UserCategory.OCCASIONAL, Duration.ZERO), List.of(), "CARD", START).total(), "0.00");
        long[] hours = {1, 2, 23, 24, 25, 72, 96, 167, 168, 169, 384};
        String[] prices = {"10", "20", "50", "50", "80", "110", "160", "180", "180", "190", "440"};
        for (int index = 0; index < hours.length; index++) {
            var session = visit(UserCategory.OCCASIONAL, Duration.ofHours(hours[index]));
            check(tariff.settle(session, List.of(), "CARD", session.leftSpaceAt()).total(), prices[index]);
        }
        var occasional = visit(UserCategory.OCCASIONAL, Duration.ofMinutes(90));
        check(regional.settle(occasional, List.of(), "MOBILE", occasional.leftSpaceAt()).total(), "12");
        require(!tariff.settle(occasional, List.of(), "CASH", occasional.leftSpaceAt()).gateAllowed());
        require(!tariff.settle(occasional, List.of(), "AUTO", occasional.leftSpaceAt()).gateAllowed());
        var subscriber = visit(UserCategory.SUBSCRIBER, Duration.ofMinutes(90));
        check(tariff.settle(subscriber, List.of(), "AUTO", subscriber.leftSpaceAt()).total(), "16");
        require(tariff.settlementMethod(subscriber, "CARD").equals("AUTO_DEBIT"));
        var employee = visit(UserCategory.AIRPORT_EMPLOYEE, Duration.ofHours(23));
        check(tariff.settle(employee, List.of(), "AUTO", employee.leftSpaceAt()).total(), "25");
        employee = visit(UserCategory.AIRPORT_EMPLOYEE, Duration.ofHours(24));
        check(tariff.settle(employee, List.of(), "AUTO", employee.leftSpaceAt()).total(), "50");
        require(tariff.settlementMethod(employee, "AUTO").equals("MONTHLY_DEBIT"));
        var staff = visit(UserCategory.AIRLINE_STAFF, Duration.ofDays(7));
        var violations = List.of(incident(Incident.Type.MISPARKING, true),
                incident(Incident.Type.ACCESSIBLE_SPACE_VIOLATION, true),
                incident(Incident.Type.ACCESSIBLE_SPACE_VIOLATION, false),
                incident(Incident.Type.PARKING_TIMEOUT, false));
        check(tariff.settle(staff, violations, "AUTO", staff.leftSpaceAt()).total(), "340");
        var transport = visit(UserCategory.PROFESSIONAL_TRANSPORT, Duration.ofHours(24));
        require(tariff.permitsEntry(transport.entry(), START));
        require(!tariff.permitsEntry(transport.entry(), Instant.parse("2027-01-01T00:00:00Z")));
        check(tariff.settle(transport, List.of(), "AUTO", transport.leftSpaceAt()).total(), "0");
        require(tariff.settlementMethod(transport, "AUTO").equals("MONTHLY_PASS"));
        require(tariff.monthlyCharges().size() == 1
                && tariff.monthlyCharges().getFirst().amount().compareTo(new BigDecimal("300.00")) == 0);
        transport = visit(UserCategory.PROFESSIONAL_TRANSPORT, Duration.ofHours(24).plusNanos(1));
        check(tariff.settle(transport, List.of(), "AUTO", transport.leftSpaceAt()).total(), "180");
        require(tariff.settlementMethod(transport, "AUTO").equals("AUTO_DEBIT"));
        require(!tariff.permitsEntry(new EntryRequest("NO-ID", "CAR", UserCategory.SUBSCRIBER,
                null, "EAST", null, "1", null, Duration.ofHours(1), false, false), START));
        require(!tariff.permitsEntry(new EntryRequest("WRONG-CATEGORY", "CAR", UserCategory.SUBSCRIBER,
                "DEMO-EMP", "EAST", null, "1", null, Duration.ofHours(1), false, false), START));
        System.out.println("PASS: XML tariffs, duration boundaries, discounts, fines and settlement routes.");
    }

    private static ParkingSession visit(UserCategory category, Duration parked) {
        String membership = switch (category) {
            case SUBSCRIBER -> "DEMO-SUB";
            case AIRPORT_EMPLOYEE -> "DEMO-EMP";
            case AIRLINE_STAFF -> "DEMO-AIR";
            case PROFESSIONAL_TRANSPORT -> "DEMO-TRN";
            case OCCASIONAL -> null;
        };
        var entry = new EntryRequest("TEST", "CAR", category, membership, "EAST",
                null, "1", null, Duration.ofDays(30), false, false);
        return new ParkingSession("test", entry, "space", "space", START.minusSeconds(600),
                START, START.plus(parked), null, parked);
    }

    private static Incident incident(Incident.Type type, boolean resolved) {
        return new Incident(type.name(), type, type.name(), "A", "space", "TEST", START, resolved);
    }

    private static void check(BigDecimal actual, String expected) {
        if (actual.compareTo(new BigDecimal(expected)) != 0) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void require(boolean passed) {
        if (!passed) throw new AssertionError("Incorrect authorization or payment route");
    }
}

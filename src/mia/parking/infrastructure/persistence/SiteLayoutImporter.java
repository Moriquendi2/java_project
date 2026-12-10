/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import static mia.parking.infrastructure.persistence.JdbcQueries.select;
import static mia.parking.infrastructure.persistence.JdbcQueries.update;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import mia.parking.core.TariffSettlementPolicy;

/** Installs airport XML once, in the same transaction as its relational references. */
public final class SiteLayoutImporter {
    private SiteLayoutImporter() { }

    public static boolean importOnce(JdbcParkingRepository repository, Path file) {
        return repository.inTransaction(() -> repository.query(connection -> {
            try {
                update(connection, "INSERT INTO SITE_IMPORT (import_id, imported_at) VALUES (1, UTC_TIMESTAMP(6))");
            } catch (SQLException failure) {
                if (failure.getErrorCode() == 1062) {
                    if (select(connection, "SELECT config_id FROM SITE_CONFIGURATION WHERE config_id = 1 FOR UPDATE",
                            row -> row.getInt(1)).isEmpty()) {
                        throw new IllegalStateException("This database used the previous TSV importer. Use an empty schema for XML deployment.");
                    }
                    return false;
                }
                throw failure;
            }
            long existing = select(connection, "SELECT COUNT(*) FROM PARKING_SPACE", row -> row.getLong(1)).getFirst();
            if (existing != 0) {
                throw new IllegalStateException("XML deployment needs an empty site. Import db.sql with @mia_seed_demo = 0 into a fresh database.");
            }
            String xml = read(file);
            AirportXml.Site site = AirportXml.read(xml);
            install(connection, site);
            update(connection, "INSERT INTO SITE_CONFIGURATION (config_id, layout_xml) VALUES (1, ?)", xml);
            return true;
        }));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read airport XML " + file, failure);
        }
    }

    /** Uses the same tariff rules for the offline demonstration. */
    public static TariffSettlementPolicy offlineTariff(Path file) {
        return offlineTariff(file, null);
    }

    /** Binds editable run-only membership data to the same XML rates. 中文：把本次运行可编辑会员接入同一 XML 费率。 */
    public static TariffSettlementPolicy offlineTariff(Path file, InMemoryParkingRepository repository) {
        var site = AirportXml.read(read(file));
        BigDecimal monthlyFee = site.passes().stream().findFirst()
                .map(AirportXml.Pass::monthlyAmount).orElse(BigDecimal.ZERO);
        if (repository != null) {
            var members = new java.util.ArrayList<mia.parking.core.domain.Membership>();
            site.members().forEach(m -> members.add(new mia.parking.core.domain.Membership(m.id(), m.category(), m.from(), m.until(), true)));
            site.passes().forEach(m -> members.add(new mia.parking.core.domain.Membership(m.id(), mia.parking.core.domain.UserCategory.PROFESSIONAL_TRANSPORT, m.from(), m.until(), true)));
            repository.configureMemberships(members, monthlyFee);
            return new TariffSettlementPolicy(site.rates(), monthlyFee, repository::activeMembership);
        }
        return new TariffSettlementPolicy(site.rates(), monthlyFee, (entry, at) -> {
            if (entry.userCategory() == mia.parking.core.domain.UserCategory.PROFESSIONAL_TRANSPORT) {
                return site.passes().stream().anyMatch(pass -> pass.id().equals(entry.subscriptionId())
                        && !at.isBefore(pass.from()) && at.isBefore(pass.until()));
            }
            return site.members().stream().anyMatch(member -> member.id().equals(entry.subscriptionId())
                    && member.category() == entry.userCategory()
                    && !at.isBefore(member.from()) && at.isBefore(member.until()));
        });
    }

    private static void install(Connection connection, AirportXml.Site site) throws SQLException {
        var layout = site.layout();
        for (var terminal : layout.terminals()) {
            update(connection, "INSERT INTO TERMINAL (terminal_id, terminal_name) VALUES (?, ?)",
                    terminal.id(), terminal.name());
        }
        for (var zone : layout.zones()) {
            long capacity = layout.spaces().stream().filter(space -> space.zoneId().equals(zone.id())).count();
            update(connection, "INSERT INTO PARKING_ZONE (zone_id, zone_name, capacity) VALUES (?, ?, ?)",
                    zone.id(), zone.name(), capacity);
        }
        for (var gate : layout.gates()) {
            update(connection, "INSERT INTO GATE (gate_id, gate_type) VALUES (?, ?)", gate.id(), gate.type().name());
        }
        for (var space : layout.spaces()) {
            update(connection, """
                    INSERT INTO PARKING_SPACE (space_id, zone_id, aisle_code, space_number, label, space_type,
                        long_stay, `accessible`, ev_charging) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, space.id(), space.zoneId(), space.aisleCode(), space.number(), space.id(), space.category().name(),
                    space.longStay(), space.accessible(), space.charging());
            for (var distance : layout.terminalDistances().getOrDefault(space.id(), java.util.Map.of()).entrySet()) {
                update(connection, "INSERT INTO SPACE_TERMINAL VALUES (?, ?, ?)",
                        space.id(), distance.getKey(), distance.getValue());
            }
            for (var distance : layout.gateDistances().getOrDefault(space.id(), java.util.Map.of()).entrySet()) {
                update(connection, "INSERT INTO SPACE_GATE VALUES (?, ?, ?)",
                        space.id(), distance.getKey(), distance.getValue());
            }
        }
        for (var airline : site.airlines().entrySet()) {
            update(connection, "INSERT INTO AIRLINE (airline_id, airline_name) VALUES (?, ?)", airline.getKey(), airline.getValue());
        }
        for (var pass : site.passes()) {
            update(connection, """
                    INSERT INTO MEMBERSHIP (membership_id, customer_category, valid_from, valid_until)
                    VALUES (?, 'PROFESSIONAL_TRANSPORT', ?, ?)
                    """, pass.id(), pass.from(), pass.until());
            update(connection, """
                    INSERT INTO TRANSPORT_MONTHLY_RATE (rate_id, monthly_fee) VALUES (1, ?)
                    ON DUPLICATE KEY UPDATE monthly_fee = VALUES(monthly_fee)
                    """, pass.monthlyAmount());
        }
        for (var member : site.members()) {
            update(connection, """
                    INSERT INTO MEMBERSHIP (membership_id, customer_category, valid_from, valid_until)
                    VALUES (?, ?, ?, ?)
                    """, member.id(), member.category().name(), member.from(), member.until());
        }
        for (var flight : site.flights()) {
            update(connection, """
                    INSERT INTO FLIGHT (airline_id, terminal_id, flight_number, direction, scheduled_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, flight.airline(), flight.terminal(), flight.number(), flight.direction().name(), flight.time());
        }
    }
}

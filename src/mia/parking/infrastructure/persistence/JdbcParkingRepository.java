/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import static mia.parking.infrastructure.persistence.JdbcQueries.instant;
import static mia.parking.infrastructure.persistence.JdbcQueries.select;
import static mia.parking.infrastructure.persistence.JdbcQueries.update;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import mia.parking.core.TariffSettlementPolicy;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.EmployeeMonthlyBill;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.FlightInfo;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.Membership;
import mia.parking.core.domain.MembershipCharge;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingSpaceCategory;
import mia.parking.core.domain.ParkingSpaceStatus;
import mia.parking.core.domain.ParkingStateSnapshot;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.domain.ParkingStay;
import mia.parking.core.domain.SettlementRecord;
import mia.parking.core.domain.SettlementResult;
import mia.parking.core.domain.UserCategory;
import mia.parking.core.port.Clock;
import mia.parking.core.port.ParkingRepository;

/** Persists parking operations in MySQL and reconstructs live state from committed records. */
public final class JdbcParkingRepository implements ParkingRepository {
    private static final String ACTIVE = "p.exited_at IS NULL AND p.canceled_at IS NULL";
    private static final String SESSION_SQL = """
            SELECT p.*, sr.relocating, sr.preferred_zone, sr.declared_flight, sr.declared_airline,
                   sr.subscription_code, v.license_plate, v.vehicle_type, s.actual_space_id, s.parked_at, s.vacated_at,
                   (SELECT f.flight_number FROM SESSION_FLIGHT sf JOIN FLIGHT f USING (flight_id)
                    WHERE sf.session_id = p.session_id ORDER BY f.scheduled_at, f.flight_id LIMIT 1) AS flight_number,
                   (SELECT SUM(TIMESTAMPDIFF(MICROSECOND, parked_at, vacated_at)) FROM SPACE_STAY
                    WHERE session_id = p.session_id AND vacated_at IS NOT NULL) AS parked_us
            FROM PARKING_SESSION p JOIN VEHICLE v USING (vehicle_id)
            LEFT JOIN SESSION_RUNTIME sr ON sr.session_id = p.session_id
            LEFT JOIN SPACE_STAY s ON s.stay_id = (
                SELECT stay_id FROM SPACE_STAY WHERE session_id = p.session_id ORDER BY parked_at DESC LIMIT 1)
            """;

    private record Flight(long id, String terminalId) { }
    private record SessionState(String assignedSpace, Instant releasedAt, Instant exitedAt) { }

    private final Path config;
    private final Clock clock;

    public JdbcParkingRepository(Path config, Clock clock) {
        this.config = config;
        this.clock = clock;
    }

    /** Checks structure before initialization without changing the database.
     * 中文：初始化前只读检查表结构，不自动执行升级或改写数据库。 */
    public void verifySchema() {
        query(connection -> {
            var tables = select(connection,
                    "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()",
                    row -> row.getString(1).toUpperCase(java.util.Locale.ROOT));
            var missing = new java.util.ArrayList<String>();
            for (String table : List.of("PARKING_ZONE", "TERMINAL", "GATE", "PARKING_SPACE", "SPACE_TERMINAL",
                    "SPACE_GATE", "AIRLINE", "FLIGHT", "VEHICLE", "MEMBERSHIP", "PARKING_SESSION", "SESSION_FLIGHT",
                    "SPACE_STAY", "SETTLEMENT", "INCIDENT", "SITE_IMPORT", "SITE_CONFIGURATION", "SPACE_RUNTIME",
                    "SESSION_RUNTIME", "TRANSPORT_MONTHLY_RATE", "MEMBERSHIP_CHARGE", "EMPLOYEE_MONTHLY_BILL", "EMPLOYEE_MONTHLY_ITEM"))
                if (!tables.contains(table)) missing.add(table);
            var columns = select(connection, """
                    SELECT CONCAT(TABLE_NAME, '.', COLUMN_NAME) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('MEMBERSHIP','SETTLEMENT')
                    """, row -> row.getString(1).toUpperCase(java.util.Locale.ROOT));
            for (String column : List.of("MEMBERSHIP.ENABLED", "SETTLEMENT.PAYMENT_STATE"))
                if (!columns.contains(column)) missing.add(column);
            if (!missing.isEmpty()) throw new IllegalStateException(
                    "数据库结构需要更新：请先备份，在 MySQL 客户端对目标库执行项目根目录 db.sql，再重新启动。\n"
                    + "Database schema needs updating: back up and execute the project db.sql for the target database, then restart.\n"
                    + "Missing / 缺少：" + String.join(", ", missing));
            return null;
        });
    }

    @Override public AirportLayout loadAirportLayout() {
        return loadSite().layout();
    }

    public TariffSettlementPolicy loadTariff() {
        AirportXml.Site site = loadSite();
        BigDecimal monthlyFee = site.passes().isEmpty() ? BigDecimal.ZERO
                : query(connection -> select(connection,
                        "SELECT monthly_fee FROM TRANSPORT_MONTHLY_RATE WHERE rate_id = 1",
                        row -> row.getBigDecimal(1)).stream().findFirst()
                        .orElseThrow(() -> new IllegalStateException("Transport monthly rate is missing.")));
        return new TariffSettlementPolicy(site.rates(), monthlyFee, this::activeMembership);
    }

    /** Eligibility lookup never creates a monthly charge. */
    private boolean activeMembership(EntryRequest entry, Instant at) {
        return loadMemberships().stream().anyMatch(m -> m.id().equals(entry.subscriptionId())
                && m.category() == entry.userCategory() && m.activeAt(at));
    }

    @Override public boolean isPersistent() { return true; }

    @Override public void createMembership(Membership member) {
        inTransaction(() -> query(connection -> {
            if (!select(connection, "SELECT membership_id FROM MEMBERSHIP WHERE membership_id = ? FOR UPDATE",
                    row -> row.getString(1), member.id()).isEmpty())
                throw new IllegalArgumentException("Membership already exists.");
            update(connection, "INSERT INTO MEMBERSHIP (membership_id, customer_category, valid_from, valid_until, enabled) VALUES (?, ?, ?, ?, ?)",
                    member.id(), member.category().name(), member.from(), member.until(), member.enabled());
            return null;
        }));
    }

    @Override public void updateMembership(Membership member) {
        inTransaction(() -> query(connection -> {
            if (select(connection, "SELECT membership_id FROM MEMBERSHIP WHERE membership_id = ? FOR UPDATE",
                    row -> row.getString(1), member.id()).isEmpty())
                throw new IllegalArgumentException("Membership not found.");
            update(connection, "UPDATE MEMBERSHIP SET customer_category = ?, valid_from = ?, valid_until = ?, enabled = ? WHERE membership_id = ?",
                    member.category().name(), member.from(), member.until(), member.enabled(), member.id());
            return null;
        }));
    }

    @Override public List<MembershipCharge> loadMembershipCharges(String id) {
        return query(connection -> select(connection,
                "SELECT * FROM MEMBERSHIP_CHARGE" + (id == null ? "" : " WHERE membership_id = ?") + " ORDER BY period_start DESC, membership_id",
                row -> new MembershipCharge(row.getString("membership_id"),
                        row.getObject("period_start", LocalDate.class), row.getBigDecimal("amount"),
                        row.getString("status"), instant(row, "recorded_at")), id == null ? new Object[0] : new Object[]{id}));
    }

    private AirportXml.Site loadSite() {
        return query(connection -> select(connection, "SELECT layout_xml FROM SITE_CONFIGURATION WHERE config_id = 1",
                row -> AirportXml.read(row.getString(1))).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Initialize the airport from XML first.")));
    }

    @Override public Optional<FlightInfo> findFlight(String number) {
        return flights("f.flight_number = ?", number).stream().findFirst();
    }

    @Override public List<FlightInfo> findFlightsByAirline(String airline) {
        return flights("(a.airline_id = ? OR a.airline_name = ?)", airline, airline);
    }

    private List<FlightInfo> flights(String filter, Object... args) {
        return query(connection -> select(connection, """
                SELECT f.*, a.airline_name FROM FLIGHT f JOIN AIRLINE a USING (airline_id)
                WHERE """ + " " + filter + " ORDER BY ABS(TIMESTAMPDIFF(SECOND, ?, f.scheduled_at)), f.flight_id",
                row -> new FlightInfo(row.getString("flight_number"), row.getString("terminal_id"),
                        row.getString("airline_name"), instant(row, "scheduled_at"),
                        FlightInfo.Direction.valueOf(row.getString("direction"))), withTime(args)));
    }

    private Object[] withTime(Object[] args) {
        Object[] values = java.util.Arrays.copyOf(args, args.length + 1);
        values[args.length] = clock.now();
        return values;
    }

    @Override public void saveTransition(ParkingSession session, List<ParkingSpace> spaces, List<Incident> incidents) {
        inTransaction(() -> {
            ParkingRepository.super.saveTransition(session, spaces, incidents);
            return null;
        });
    }

    @FunctionalInterface
    interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private final ThreadLocal<Connection> transaction = new ThreadLocal<>();

    <T> T query(SqlWork<T> work) {
        try {
            Connection current = transaction.get();
            if (current != null) {
                return work.run(current);
            }
            try (Connection connection = DatabaseConnection.open(config)) {
                return work.run(connection);
            }
        } catch (IOException | SQLException failure) {
            throw new IllegalStateException("MySQL parking data operation failed: " + failure.getMessage(), failure);
        }
    }

    <T> T inTransaction(Supplier<T> work) {
        if (transaction.get() != null) {
            return work.get();
        }
        return query(connection -> {
            connection.setAutoCommit(false);
            transaction.set(connection);
            try {
                T result = work.get();
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            } finally {
                transaction.remove();
            }
        });
    }

    @Override
    public List<ParkingSpace> loadSpaces() {
        return query(connection -> select(connection, """
                SELECT s.*, CASE WHEN r.space_id IS NULL THEN COALESCE(ov.license_plate, rv.license_plate)
                         ELSE r.assigned_plate END AS plate,
                    CASE
                        WHEN NOT s.enabled THEN 'DISABLED'
                        WHEN r.space_status IS NOT NULL THEN r.space_status
                        WHEN stay.stay_id IS NOT NULL AND occupant.allocated_space_id <> s.space_id THEN 'MISPARKED'
                        WHEN stay.stay_id IS NOT NULL THEN 'OCCUPIED'
                        WHEN reserved.session_id IS NOT NULL THEN 'RESERVED'
                        ELSE 'FREE'
                    END AS space_status
                FROM PARKING_SPACE s
                LEFT JOIN SPACE_RUNTIME r USING (space_id)
                LEFT JOIN SPACE_STAY stay ON stay.occupied_space = s.space_id
                LEFT JOIN PARKING_SESSION occupant ON occupant.session_id = stay.session_id
                LEFT JOIN VEHICLE ov ON ov.vehicle_id = occupant.vehicle_id
                LEFT JOIN PARKING_SESSION reserved ON reserved.active_assignment = s.space_id
                LEFT JOIN VEHICLE rv ON rv.vehicle_id = reserved.vehicle_id
                ORDER BY s.zone_id, s.aisle_code, s.space_number
                """, row -> new ParkingSpace(row.getString("space_id"), row.getString("zone_id"),
                row.getString("label"), ParkingSpaceCategory.valueOf(row.getString("space_type")),
                row.getBoolean("accessible"), row.getBoolean("ev_charging"), row.getBoolean("enabled"),
                ParkingSpaceStatus.valueOf(row.getString("space_status")), row.getString("plate"))));
    }

    @Override
    public List<ParkingSession> loadActiveSessions() {
        return sessions("WHERE " + ACTIVE + " ORDER BY p.assigned_at, p.session_id");
    }

    @Override
    public Optional<ParkingSession> findSessionById(String sessionId) {
        return sessions("WHERE p.session_id = ?", sessionId).stream().findFirst();
    }

    @Override
    public Optional<ParkingSession> findActiveSessionByPlate(String plate) {
        return sessions("WHERE v.license_plate = ? AND p.active_vehicle_id = v.vehicle_id", plate)
                .stream().findFirst();
    }

    private List<ParkingSession> sessions(String predicate, Object... parameters) {
        return query(connection -> select(connection, SESSION_SQL + predicate,
                row -> readSession(connection, row), parameters));
    }

    private static ParkingSession readSession(Connection connection, ResultSet row) throws SQLException {
        EntryRequest entry = new EntryRequest(row.getString("license_plate"), row.getString("vehicle_type"),
                UserCategory.valueOf(row.getString("customer_category")),
                coalesce(row.getString("subscription_code"), row.getString("membership_id")),
                row.getString("entry_gate_id"), coalesce(row.getString("declared_flight"), row.getString("flight_number")),
                row.getString("destination_terminal_id"),
                coalesce(row.getString("declared_airline"), row.getString("declared_airline_id")),
                Duration.ofMinutes(row.getLong("expected_stay_minutes")),
                row.getBoolean("needs_accessible"), row.getBoolean("needs_charging"), row.getString("preferred_zone"));
        long micros = row.getLong("parked_us");
        Duration duration = row.wasNull() ? null : Duration.of(micros, ChronoUnit.MICROS);
        String id = row.getString("session_id");
        List<ParkingStay> stays = select(connection, """
                SELECT actual_space_id, parked_at, vacated_at FROM SPACE_STAY
                WHERE session_id = ? ORDER BY parked_at
                """, stay -> new ParkingStay(stay.getString(1), instant(stay, "parked_at"),
                instant(stay, "vacated_at")), id);
        return new ParkingSession(id, entry, row.getString("allocated_space_id"),
                row.getString("actual_space_id"), instant(row, "entered_at"),
                stays.isEmpty() ? null : stays.getFirst().parkedAt(), instant(row, "vacated_at"),
                instant(row, "exited_at"), duration, stays, row.getBoolean("relocating"));
    }

    private static String coalesce(String first, String second) {
        return first == null ? second : first;
    }

    @Override
    public void saveSession(ParkingSession session) {
        if (session.exitedAt() != null) {
            throw new IllegalArgumentException("Use saveExit to record the exit gate and payment method.");
        }
        inTransaction(() -> query(connection -> {
            Optional<SessionState> stored = lockSession(connection, session.id());
            if (stored.isEmpty()) {
                insertSession(connection, session);
            } else {
                SessionState previous = stored.get();
                if (previous.exitedAt() != null || !previous.assignedSpace().equals(session.assignedSpaceId())) {
                    throw new IllegalArgumentException("Session is closed or its assigned space changed: " + session.id());
                }
                saveStay(connection, session, previous);
            }
            saveRequestMetadata(connection, session);
            return null;
        }));
    }

    private static Optional<SessionState> lockSession(Connection connection, String id) throws SQLException {
        return select(connection, """
                SELECT allocated_space_id, assigned_at, assignment_released_at, exited_at
                FROM PARKING_SESSION WHERE session_id = ? AND canceled_at IS NULL FOR UPDATE
                """, row -> new SessionState(row.getString(1),
                instant(row, "assignment_released_at"), instant(row, "exited_at")), id).stream().findFirst();
    }

    private static void insertSession(Connection connection, ParkingSession session) throws SQLException {
        EntryRequest entry = session.entry();
        Instant enteredAt = session.enteredAt();
        if (enteredAt == null) {
            throw new IllegalArgumentException("An entry timestamp is required for a new session.");
        }
        String space = session.assignedSpaceId();
        boolean available = select(connection, """
                SELECT enabled FROM PARKING_SPACE WHERE space_id = ? FOR UPDATE
                """, row -> row.getBoolean(1), space).stream().findFirst().orElse(false);
        if (!available || !select(connection, "SELECT stay_id FROM SPACE_STAY WHERE occupied_space = ? FOR UPDATE",
                row -> row.getLong(1), space).isEmpty()) {
            throw new IllegalStateException("The assigned space is unavailable: " + space);
        }

        String terminal = optionalId(connection, "SELECT terminal_id FROM TERMINAL WHERE terminal_id = ?",
                entry.terminalId(), "terminal");
        String airline = entry.airline() == null ? null : select(connection,
                "SELECT airline_id FROM AIRLINE WHERE airline_id = ? OR airline_name = ? ORDER BY airline_id LIMIT 1",
                row -> row.getString(1), entry.airline(), entry.airline()).stream().findFirst().orElse(null);
        Flight flight = entry.flightNumber() == null ? null : findFlight(connection, entry.flightNumber(), airline, enteredAt);
        String destination = terminal;
        if (destination == null && flight != null) {
            destination = flight.terminalId();
        }
        if (destination == null && airline != null) {
            Flight airlineFlight = findFlight(connection, null, airline, enteredAt);
            if (airlineFlight != null) {
                destination = airlineFlight.terminalId();
            }
        }
        if (destination == null) {
            destination = select(connection, """
                    SELECT terminal_id FROM SPACE_TERMINAL WHERE space_id = ?
                    ORDER BY walking_distance_m, terminal_id LIMIT 1
                    """, row -> row.getString(1), space).stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("No destination for space " + space));
        }

        String membership = null;
        if (entry.userCategory() != UserCategory.OCCASIONAL) {
            membership = select(connection, """
                    SELECT membership_id FROM MEMBERSHIP
                    WHERE membership_id = ? AND enabled = TRUE AND customer_category = ? AND valid_from <= ?
                      AND (valid_until IS NULL OR valid_until > ?) FOR UPDATE
                    """, row -> row.getString(1), entry.subscriptionId(),
                    entry.userCategory().name(), enteredAt, enteredAt).stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "An active matching membership is required for " + entry.userCategory()));
            if (entry.userCategory() == UserCategory.PROFESSIONAL_TRANSPORT) {
                LocalDate period = enteredAt.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
                BigDecimal fee = select(connection, "SELECT monthly_fee FROM TRANSPORT_MONTHLY_RATE WHERE rate_id = 1",
                        row -> row.getBigDecimal(1)).stream().findFirst()
                        .orElseThrow(() -> new IllegalStateException("Transport monthly rate is missing."));
                update(connection, """
                        INSERT INTO MEMBERSHIP_CHARGE (membership_id, period_start, amount, status, recorded_at)
                        VALUES (?, ?, ?, 'PAID', ?) AS incoming
                        ON DUPLICATE KEY UPDATE membership_id = incoming.membership_id
                        """, membership, period, fee, enteredAt);
            }
        }
        update(connection, """
                INSERT INTO VEHICLE (license_plate, vehicle_type) VALUES (?, ?) AS incoming
                ON DUPLICATE KEY UPDATE vehicle_type = incoming.vehicle_type
                """, entry.plate(), entry.vehicleType());
        long vehicle = select(connection, "SELECT vehicle_id FROM VEHICLE WHERE license_plate = ?",
                row -> row.getLong(1), entry.plate()).getFirst();
        long expected = entry.expectedDuration() == null ? 1439 :
                Math.max(1, entry.expectedDuration().plusSeconds(59).toMinutes());
        update(connection, """
                INSERT INTO PARKING_SESSION (session_id, vehicle_id, membership_id, allocated_space_id,
                    destination_terminal_id, declared_terminal_id, declared_airline_id, entry_gate_id,
                    customer_category, assigned_at, entered_at, expected_stay_minutes, needs_accessible, needs_charging)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, session.id(), vehicle, membership, space, destination, terminal, airline, entry.entryGateId(),
                entry.userCategory().name(), enteredAt, enteredAt, expected, entry.accessibleSpaceRequired(),
                entry.chargingSpaceRequired());
        if (flight != null) {
            update(connection, "INSERT INTO SESSION_FLIGHT (session_id, flight_id) VALUES (?, ?)",
                    session.id(), flight.id());
        }
        saveStay(connection, session, new SessionState(space, null, null));
    }

    private static String optionalId(Connection connection, String sql, String value, String label)
            throws SQLException {
        if (value == null || value.isBlank()) {
            return null;
        }
        return select(connection, sql, row -> row.getString(1), value.trim()).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown " + label + ": " + value));
    }

    private static Flight findFlight(Connection connection, String number, String airline, Instant at)
            throws SQLException {
        if ((number == null || number.isBlank()) && airline == null) {
            return null;
        }
        String flightNumber = number == null || number.isBlank() ? null : number.trim();
        return select(connection, """
                SELECT flight_id, terminal_id FROM FLIGHT
                WHERE (? IS NULL OR flight_number = ?) AND (? IS NULL OR airline_id = ?)
                ORDER BY ABS(TIMESTAMPDIFF(SECOND, ?, scheduled_at)), scheduled_at, flight_id LIMIT 1
                """, row -> new Flight(row.getLong(1), row.getString(2)),
                flightNumber, flightNumber, airline, airline, at).stream().findFirst().orElse(null);
    }

    private static void saveRequestMetadata(Connection connection, ParkingSession session) throws SQLException {
        EntryRequest entry = session.entry();
        update(connection, """
                INSERT INTO SESSION_RUNTIME (session_id, relocating, declared_flight, declared_airline,
                    subscription_code, preferred_zone) VALUES (?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE relocating = incoming.relocating
                """, session.id(), session.relocating(), entry.flightNumber(), entry.airline(),
                entry.subscriptionId(), entry.preferredZoneId());
    }

    private static void saveStay(Connection connection, ParkingSession session, SessionState state) throws SQLException {
        for (ParkingStay stay : session.stays()) {
            update(connection, """
                    UPDATE SPACE_STAY SET vacated_at = ?
                    WHERE session_id = ? AND parked_at = ? AND actual_space_id = ?
                      AND vacated_at IS NULL AND ? IS NOT NULL
                    """, stay.leftAt(), session.id(), stay.parkedAt(), stay.spaceId(), stay.leftAt());
            update(connection, """
                    INSERT INTO SPACE_STAY (session_id, actual_space_id, parked_at, vacated_at)
                    SELECT ?, ?, ?, ? WHERE NOT EXISTS (
                        SELECT 1 FROM SPACE_STAY WHERE session_id = ? AND parked_at = ?
                    )
                    """, session.id(), stay.spaceId(), stay.parkedAt(), stay.leftAt(), session.id(), stay.parkedAt());
        }
        if (state.releasedAt() == null && session.leftSpaceAt() != null && !session.relocating()) {
            update(connection, "UPDATE PARKING_SESSION SET assignment_released_at = ? WHERE session_id = ?",
                    session.leftSpaceAt(), session.id());
        }
    }

    @Override
    public void saveSpace(ParkingSpace space) {
        inTransaction(() -> query(connection -> {
            update(connection, "UPDATE PARKING_SPACE SET enabled = ? WHERE space_id = ?", space.enabled(), space.id());
            update(connection, """
                    INSERT INTO SPACE_RUNTIME (space_id, space_status, assigned_plate) VALUES (?, ?, ?) AS incoming
                    ON DUPLICATE KEY UPDATE space_status = incoming.space_status, assigned_plate = incoming.assigned_plate
                    """, space.id(), space.status().name(), space.assignedPlate());
            return null;
        }));
    }

    @Override
    public void saveIncident(Incident incident) {
        query(connection -> update(connection, """
                INSERT INTO INCIDENT (incident_id, session_id, space_id, zone_id, reported_plate, incident_type,
                    message, detected_at, resolved)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE resolved = incoming.resolved
                """, incident.id(), incident.sessionId(), incident.spaceId(), incident.zoneId(), incident.plate(),
                incident.type().name(), incident.message(), incident.occurredAt(), incident.resolved()));
    }

    @Override
    public void saveSettlement(SettlementResult settlement) {
        saveSettlementAttempt(settlement, "UNSPECIFIED", clock.now());
    }

    @Override public List<SettlementRecord> loadSettlements(int limit) {
        return settlements("ORDER BY t.recorded_at DESC, t.settlement_id DESC LIMIT ?", Math.max(0, limit));
    }

    @Override public List<SettlementRecord> loadSettlements(Instant from, Instant to) {
        return settlements("WHERE t.recorded_at >= ? AND t.recorded_at < ? ORDER BY t.recorded_at DESC, t.settlement_id DESC", from, to);
    }

    private List<SettlementRecord> settlements(String filter, Object... parameters) {
        return query(connection -> select(connection, """
                SELECT t.*, v.license_plate, p.customer_category FROM SETTLEMENT t
                JOIN PARKING_SESSION p ON p.session_id = t.session_id
                JOIN VEHICLE v ON v.vehicle_id = p.vehicle_id
                """ + filter, row -> {
            BigDecimal fee = row.getBigDecimal("parking_fee");
            BigDecimal fine = row.getBigDecimal("fine_amount");
            return new SettlementRecord(row.getString("license_plate"), UserCategory.valueOf(row.getString("customer_category")),
                    row.getString("settlement_method"), instant(row, "recorded_at"),
                    new SettlementResult(row.getString("session_id"), fee, fine, fee.add(fine),
                            "PAID".equals(row.getString("payment_state")), row.getBoolean("gate_allowed")));
        }, parameters));
    }

    @Override public List<Membership> loadMemberships() {
        return query(connection -> select(connection, """
                SELECT membership_id, customer_category, valid_from, valid_until, enabled
                FROM MEMBERSHIP ORDER BY membership_id
                """, row -> new Membership(row.getString("membership_id"),
                UserCategory.valueOf(row.getString("customer_category")),
                instant(row, "valid_from"), instant(row, "valid_until"), row.getBoolean("enabled"))));
    }

    @Override public void saveSettlementAttempt(SettlementResult settlement, String method, Instant at) {
        query(connection -> {
            insertSettlement(connection, settlement, method, at);
            return null;
        });
    }

    private static void insertSettlement(Connection connection, SettlementResult settlement, String method, Instant at)
            throws SQLException {
        update(connection, """
                INSERT INTO SETTLEMENT
                    (session_id, settlement_method, parking_fee, fine_amount, status, payment_state, gate_allowed, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, settlement.sessionId(), method == null || method.isBlank() ? "UNSPECIFIED" : method,
                settlement.parkingFee(), settlement.fine(), settlement.paid() || settlement.gateAllowed()
                    ? "SUCCEEDED" : "FAILED", settlement.paid()?"PAID":settlement.gateAllowed()?"DEFERRED":"FAILED",settlement.gateAllowed(), at);
    }

    @Override
    public void saveExit(ParkingSession session, SettlementResult settlement, String gate, String method,
                         List<ParkingSpace> spaces, List<Incident> incidents) {
        inTransaction(() -> query(connection -> {
            SessionState state = lockSession(connection, session.id()).orElseThrow();
            if (state.exitedAt() != null) {
                return null;
            }
            Instant at = session.exitedAt();
            if (at == null || !settlement.gateAllowed() || !session.id().equals(settlement.sessionId())) {
                throw new IllegalArgumentException("A matching authorized settlement and exit time are required.");
            }
            if (!select(connection, "SELECT stay_id FROM SPACE_STAY WHERE parked_session = ?",
                    row -> row.getLong(1), session.id()).isEmpty()) {
                throw new IllegalStateException("Vehicle must leave the parking space before exit: " + session.id());
            }
            insertSettlement(connection, settlement, method, at);
            if(!settlement.paid()&&"MONTHLY_DEBIT".equals(method))EmployeeBillingJdbc.add(connection,session,settlement);
            update(connection, """
                    UPDATE PARKING_SESSION SET exit_gate_id = ?, exited_at = ?,
                        assignment_released_at = COALESCE(assignment_released_at, ?)
                    WHERE session_id = ?
                    """, gate, at, at, session.id());
            saveRequestMetadata(connection, session);
            spaces.forEach(this::saveSpace);
            incidents.forEach(this::saveIncident);
            return null;
        }));
    }

    @Override
    public void restoreState(ParkingStateSnapshot snapshot) {
        // MySQL already contains the committed state. Replaying a cache could roll it back.
    }

    /** Reads employee receivables from the authoritative database. 中文：从权威数据库读取员工应收账单。 */
    @Override public List<EmployeeMonthlyBill> loadEmployeeBills(){return query(EmployeeBillingJdbc::load);}
    /** Serializes collection against competing callers and restarts. 中文：串行处理并发扣款及重启重试。 */
    @Override public EmployeeMonthlyBill collectEmployeeBill(String member,LocalDate month,Instant at,java.util.function.Predicate<EmployeeMonthlyBill> debit){
        return inTransaction(()->query(connection->EmployeeBillingJdbc.collect(connection,member,month,at,debit)));
    }

    @Override
    public List<Incident> loadRecentIncidents(int limit) {
        return query(connection -> select(connection, """
                SELECT * FROM INCIDENT ORDER BY detected_at DESC, incident_id DESC LIMIT ?
                """, row -> new Incident(row.getString("incident_id"),
                Incident.Type.valueOf(row.getString("incident_type")), row.getString("message"),
                row.getString("zone_id"), row.getString("space_id"), row.getString("reported_plate"),
                instant(row, "detected_at"), row.getBoolean("resolved"), row.getString("session_id")), Math.max(0, limit)));
    }

    @Override
    public ParkingStatistics loadStatistics(Instant from, Instant to) {
        return inTransaction(() -> query(connection -> JdbcParkingReports.summary(connection, from, to, clock.now())));
    }

    Instant currentTime() {
        return clock.now();
    }

    public Optional<Instant> lastActivity() {
        return query(connection -> select(connection, """
                SELECT MAX(moment) AS last_activity FROM (
                    SELECT MAX(entered_at) AS moment FROM PARKING_SESSION
                    UNION ALL SELECT MAX(exited_at) FROM PARKING_SESSION
                    UNION ALL SELECT MAX(parked_at) FROM SPACE_STAY
                    UNION ALL SELECT MAX(vacated_at) FROM SPACE_STAY
                    UNION ALL SELECT MAX(detected_at) FROM INCIDENT
                    UNION ALL SELECT MAX(attempted_at) FROM EMPLOYEE_MONTHLY_BILL
                ) AS activity
                """, row -> Optional.ofNullable(instant(row, "last_activity"))).getFirst());
    }

    public JdbcParkingReports reports() {
        return new JdbcParkingReports(this);
    }
}

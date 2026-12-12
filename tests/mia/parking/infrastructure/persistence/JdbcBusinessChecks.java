/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import mia.parking.core.DefaultParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;

/** Opt-in acceptance against an already prepared, isolated MySQL schema.
 * 中文：只在显式指定且已准备好的独立 MySQL 测试库中执行，保留测试记录供核查。
 */
public final class JdbcBusinessChecks {
    /** Utility entry. 中文：测试工具不创建实例。 */
    private JdbcBusinessChecks() { }
    /** Requires an explicit config and a schema whose name ends in _test.
     * 中文：要求明确配置及以 _test 结尾的数据库名，不创建或清空数据库。
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Supply an isolated test database properties file.");
        Path config = Path.of(args[0]); var properties = new Properties();
        try (var input = Files.newInputStream(config)) { properties.load(input); }
        String url = properties.getProperty("jdbc.url", "");
        if (!url.matches("jdbc:mysql://[^/]+/[A-Za-z0-9_]+_test(?:\\?.*)?"))
            throw new IllegalArgumentException("The explicit database schema name must end in _test.");
        var clock = new SimulationClock(Instant.parse("2026-12-09T08:00:00Z"));
        var repository = new JdbcParkingRepository(config, clock);
        SiteLayoutImporter.importOnce(repository, Path.of("config/mia.xml"));
        require(!SiteLayoutImporter.importOnce(repository, Path.of("config/mia.xml")), "second startup must not reimport XML");
        require(repository.loadActiveSessions().isEmpty(), "test database must have no active visits");
        var layout = repository.loadAirportLayout(); var hardware = new SimulatedDeviceGateway(); hardware.configure(layout, clock);
        var service = new DefaultParkingControlService(repository, new InMemorySnapshotStore(), clock, hardware, repository.loadTariff());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String memberId = "JDBC-" + suffix;
        var member = new Membership(memberId, UserCategory.SUBSCRIBER, clock.now().minusSeconds(60), null, true);
        service.createMembership(member);
        var visit = park(service, hardware, layout, "JDBC-SUB-" + suffix, UserCategory.SUBSCRIBER, memberId);
        clock.advance(Duration.ofMinutes(90)); var quote = service.getBillingQuote(visit.id());
        service.updateMembership(new Membership(memberId, UserCategory.AIRLINE_STAFF, member.validFrom(), null, false));
        hardwareDeparture(service, hardware, visit);
        String exit = layout.gatesFor(visit.actualSpaceId(), false).getFirst().id();
        require(!service.handleExit(new ExitRequest(visit.entry().plate(), exit, "CASH")).gateAllowed(), "cash refusal recorded");
        var paid = service.handleExit(new ExitRequest(visit.entry().plate(), exit, "AUTO"));
        require(paid.gateAllowed() && paid.total().compareTo(quote.total()) == 0, "admitted rights survive member disable");
        var records = service.getSettlements(clock.now().minus(Duration.ofDays(1)), clock.now().plusSeconds(1)).stream()
                .filter(r -> r.result().sessionId().equals(visit.id())).toList();
        require(records.size() == 2 && records.stream().filter(r -> r.result().gateAllowed()).count() == 1, "attempt and success persisted");
        var reopened = new JdbcParkingRepository(config, clock);
        require(reopened.loadMemberships().stream().anyMatch(m -> m.id().equals(memberId) && !m.enabled()), "member edit survives repository restart");
        require(reopened.findSessionById(visit.id()).orElseThrow().exitedAt() != null, "visit exit persisted");
        String passId = "PASS-" + suffix;
        service.createMembership(new Membership(passId, UserCategory.PROFESSIONAL_TRANSPORT, member.validFrom(), null, true));
        boolean transportSupported=layout.spaces().stream().anyMatch(s->s.category()==ParkingSpaceCategory.COMMERCIAL||s.category()==ParkingSpaceCategory.PROFESSIONAL_TRANSPORT);
        for (int i = 0; transportSupported && i < 2; i++) {
            var transport = park(service, hardware, layout, "JDBC-PASS-" + suffix + "-" + i, UserCategory.PROFESSIONAL_TRANSPORT, passId);
            service.getBillingQuote(transport.id()); clock.advance(Duration.ofMinutes(1)); hardwareDeparture(service, hardware, transport);
            String gate = layout.gatesFor(transport.actualSpaceId(), false).getFirst().id();
            require(service.handleExit(new ExitRequest(transport.entry().plate(), gate, "AUTO")).gateAllowed(), "transport exit");
        }
        if(transportSupported) require(service.getMembershipCharges(passId).size() == 1, "monthly ledger unique in MySQL");
        else {
            // Regional intentionally defines no commercial spaces. 中文：Regional 配置明确不提供商用车位。
            String gate=layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id();
            var denied=service.handleEntry(new EntryRequest("NO-COMMERCIAL-"+suffix,"COMMERCIAL",UserCategory.PROFESSIONAL_TRANSPORT,passId,gate,null,layout.terminals().getFirst().id(),null,Duration.ofHours(3),false,false));
            require(!denied.accepted()&&service.getMembershipCharges(passId).isEmpty(),"unsupported commercial admission neither allocates nor charges");
        }
        var stats = service.getStatistics(clock.now().minus(Duration.ofDays(1)), clock.now().plusSeconds(1));
        require(stats.completedSessions() >= (transportSupported?3:1) && !stats.terminalVisits().isEmpty() && !stats.occupancySeries().isEmpty(), "JDBC report and attendance connected");
        System.out.println("PASS: MySQL membership writes, admitted rights, receipts, monthly uniqueness and history reports; records retained with suffix " + suffix);
    }
    /** Registers and parks a real database visit. 中文：登记并停入数据库中的会话。 */
    private static ParkingSession park(DefaultParkingControlService service, SimulatedDeviceGateway hardware, AirportLayout layout,
                                       String plate, UserCategory category, String member) {
        String gate = layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id();
        var result = service.handleEntry(new EntryRequest(plate, category == UserCategory.PROFESSIONAL_TRANSPORT ? "COMMERCIAL" : "CAR", category, member,
                gate, null, layout.terminals().getFirst().id(), null, Duration.ofHours(3), false, false));
        require(result.accepted(), "database entry"); service.handleSpaceEvent(hardware.detectArrival(result.assignedSpaceId(), plate));
        return service.getActiveSessions().stream().filter(s -> s.id().equals(result.sessionId())).findFirst().orElseThrow();
    }
    /** Applies the sensor departure. 中文：确认传感器离位。 */
    private static void hardwareDeparture(DefaultParkingControlService service, SimulatedDeviceGateway hardware, ParkingSession visit) {
        service.handleSpaceEvent(hardware.detectDeparture(visit.actualSpaceId(), visit.entry().plate()));
    }
    /** Reports a concrete acceptance condition. 中文：报告具体验收条件。 */
    private static void require(boolean value, String label) { if (!value) throw new AssertionError(label); }
}

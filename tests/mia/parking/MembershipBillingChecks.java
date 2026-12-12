/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.List;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.core.port.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.DemoAirports;

/** Behavioral acceptance for editable memberships, pure quotes and receipts.
 * 中文：验证会员编辑、纯报价、月费及结算账单的实际行为。
 */
public final class MembershipBillingChecks {
    private static final Instant START = Instant.parse("2026-12-09T08:00:00Z");
    private static int checks;
    /** Utility entry. 中文：测试工具不创建实例。 */
    private MembershipBillingChecks() { }
    /** Runs business scenarios independently from a database. 中文：独立于数据库运行业务场景。 */
    public static void main(String[] args) {
        membershipEdits(); paymentAttempts(); monthlyLedger(); missingMonthlyRate(); restoredPlateCase();
        System.out.println("PASS: " + checks + " membership, quote, payment and monthly-ledger assertions");
    }
    /** Wires the same official policy as the application. 中文：装配与应用相同的正式策略。 */
    private static final class Fixture {
        final SimulationClock clock = new SimulationClock(START);
        final AirportLayout layout = DemoAirports.mia();
        final InMemoryParkingRepository repository = new InMemoryParkingRepository(layout, clock);
        final SimulatedDeviceGateway hardware = new SimulatedDeviceGateway();
        final CountingGateway gateway = new CountingGateway(hardware);
        final InMemorySnapshotStore snapshots;
        final TariffSettlementPolicy policy;
        final DefaultParkingControlService service;
        /** Starts an isolated fixture, optionally sharing a snapshot. 中文：创建独立现场，可传入旧快照。 */
        Fixture(InMemorySnapshotStore snapshots) {
            this.snapshots = snapshots; hardware.configure(layout, clock);
            policy = SiteLayoutImporter.offlineTariff(Path.of("config/mia.xml"), repository);
            service = new DefaultParkingControlService(repository, snapshots, clock, gateway, policy);
        }
        /** Uses an ordinary isolated snapshot. 中文：创建独立快照仓库。 */
        Fixture() { this(new InMemorySnapshotStore()); }
        /** Creates valid entrance data. 中文：创建有效入场请求。 */
        EntryRequest request(String plate, UserCategory category, String member) {
            return new EntryRequest(plate, category == UserCategory.PROFESSIONAL_TRANSPORT ? "COMMERCIAL" : "CAR", category, member,
                    layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(), null,
                    layout.terminals().getFirst().id(), null, Duration.ofHours(3), false, false);
        }
        /** Enters and parks a visit. 中文：登记并确认停车。 */
        ParkingSession park(String plate, UserCategory category, String member) {
            var entry = service.handleEntry(request(plate, category, member)); require(entry.accepted(), "entry " + plate);
            service.handleSpaceEvent(hardware.detectArrival(entry.assignedSpaceId(), plate));
            return service.getActiveSessions().stream().filter(s -> s.id().equals(entry.sessionId())).findFirst().orElseThrow();
        }
        /** Confirms departure from the actual space. 中文：确认车辆离位。 */
        void depart(ParkingSession session) { service.handleSpaceEvent(hardware.detectDeparture(session.actualSpaceId(), session.entry().plate())); }
        /** Settles at a valid configured exit. 中文：在合法出口结算。 */
        SettlementResult exit(ParkingSession session, String method) {
            String gate = layout.gatesFor(session.actualSpaceId(), false).getFirst().id();
            return service.handleExit(new ExitRequest(session.entry().plate(), gate, method));
        }
    }
    /** Verifies creation, edits, validity and admitted-session rights. 中文：验证新增、修改、有效期及已入场权益。 */
    private static void membershipEdits() {
        var f = new Fixture();
        Membership member = new Membership("TEST-SUB", UserCategory.SUBSCRIBER, START.minusSeconds(60), START.plus(Duration.ofDays(3)), true);
        f.service.createMembership(member);
        require(!f.service.isPersistent(), "offline storage is reported correctly");
        money(f.service.getTransportMonthlyFee(), "300");
        rejected(() -> f.service.getBillingQuote("missing"), "unknown quote session");
        rejected(() -> f.service.getSettlements(START, START), "empty history interval");
        rejected(() -> f.service.updateMembership(new Membership("MISSING", UserCategory.SUBSCRIBER, START, null)), "unknown membership update");
        rejected(() -> f.service.createMembership(member), "duplicate ID");
        rejected(() -> new Membership("BAD", UserCategory.OCCASIONAL, START, null, true), "occasional is not membership");
        rejected(() -> new Membership("BAD", UserCategory.SUBSCRIBER, START, START, true), "invalid date interval");
        require(!member.activeAt(member.validUntil()), "end date exclusive");
        var visit = f.park("RIGHTS", UserCategory.SUBSCRIBER, member.id());
        f.clock.advance(Duration.ofMinutes(90));
        var quote = f.service.getBillingQuote(visit.id()); money(quote.total(), "16"); require(quote.estimated(), "parked quote is estimated");
        f.service.getBillingQuote(visit.id());
        require(f.gateway.calls == 0 && f.service.getSettlements(START, f.clock.now().plusSeconds(1)).isEmpty(), "preview never pays or writes receipt");
        f.service.updateMembership(new Membership(member.id(), UserCategory.AIRLINE_STAFF, START, null, false));
        require(!f.service.handleEntry(f.request("NEW-RIGHTS", UserCategory.SUBSCRIBER, member.id())).accepted(), "disabled membership rejects future entry");
        f.depart(visit); require(!f.service.getBillingQuote(visit.id()).estimated(), "departed price fixed");
        f.service.saveSnapshot();
        var restarted = new Fixture(f.snapshots); restarted.clock.restore(f.clock.now()); restarted.service.restoreSnapshot();
        require(restarted.service.getMemberships().stream().noneMatch(m -> m.id().equals(member.id())), "offline edits reset after restart");
        var result = restarted.exit(visit, "AUTO"); require(result.gateAllowed(), "restored admitted visit settles even if membership is no longer present"); money(result.total(), "16");
        var ledger = restarted.service.getSettlements(START, restarted.clock.now().plusSeconds(1));
        require(ledger.size() == 1 && ledger.getFirst().category() == UserCategory.SUBSCRIBER, "receipt retains original category");
        f.service.updateMembership(new Membership(member.id(), UserCategory.AIRLINE_STAFF, START, null, true));
        require(f.service.handleEntry(f.request("NEW-STAFF", UserCategory.AIRLINE_STAFF, member.id())).accepted(), "new category applies to new entry");
        require(!f.service.handleEntry(f.request("WRONG-CATEGORY", UserCategory.SUBSCRIBER, member.id())).accepted(), "old category rejected for new entry");
        f.service.createMembership(new Membership("FUTURE", UserCategory.SUBSCRIBER, f.clock.now().plusSeconds(1), null, true));
        require(!f.service.handleEntry(f.request("FUTURE-CAR", UserCategory.SUBSCRIBER, "FUTURE")).accepted(), "not-yet-valid member rejected");
    }
    /** Verifies one capture per attempt, retry and history boundaries. 中文：验证单次支付采集、重试及历史区间。 */
    private static void paymentAttempts() {
        var f = new Fixture(); var visit = f.park("PAYMENT", UserCategory.OCCASIONAL, null);
        f.clock.advance(Duration.ofMinutes(90)); f.depart(visit);
        var fixed = f.service.getBillingQuote(visit.id());
        f.clock.advance(Duration.ofMinutes(30));
        require(f.service.getBillingQuote(visit.id()).equals(fixed), "departure freezes the complete quote");
        require(!f.exit(visit, "CASH").gateAllowed() && f.gateway.calls == 0, "cash rejected before capture");
        f.gateway.approve = false; require(!f.exit(visit, "CARD").gateAllowed(), "payment failure retained");
        require(f.service.getActiveSessions().size() == 1 && f.gateway.calls == 1, "one failed capture, visit stays active");
        f.gateway.approve = true; var paid = f.exit(visit, "CARD"); require(paid.gateAllowed() && f.gateway.calls == 2, "one capture for successful retry");
        money(paid.total(), "20"); require(!f.exit(visit, "CARD").gateAllowed() && f.gateway.calls == 2, "repeat exit cannot charge again");
        var attempts = f.service.getSettlements(START, f.clock.now().plusSeconds(1));
        require(attempts.size() == 3 && attempts.stream().filter(r -> r.result().gateAllowed()).count() == 1, "failed and succeeded attempts recorded once");
        require(f.service.getSettlements(START, f.clock.now()).isEmpty(), "history upper bound exclusive");
    }
    /** Verifies successful admission, per-month uniqueness and empty-space refusal. 中文：验证成功入场、每月唯一扣费及无车位拒绝。 */
    private static void monthlyLedger() {
        var f = new Fixture();
        f.service.createMembership(new Membership("PASS", UserCategory.PROFESSIONAL_TRANSPORT, START.minusSeconds(1), START.plus(Duration.ofDays(100)), true));
        var request = f.request("PASS-0", UserCategory.PROFESSIONAL_TRANSPORT, "PASS");
        require(f.policy.permitsEntry(request, START) && f.service.getMembershipCharges(null).isEmpty(), "eligibility query does not charge");
        f.service.getSpaces(null).forEach(space -> f.service.setSpaceEnabled(space.id(), false));
        require(!f.service.handleEntry(request).accepted() && f.service.getMembershipCharges(null).isEmpty(), "no space means no monthly charge");
        f.service.getSpaces(null).forEach(space -> f.service.setSpaceEnabled(space.id(), true));
        for (int i = 0; i < 2; i++) { var visit = f.park("PASS-" + i, UserCategory.PROFESSIONAL_TRANSPORT, "PASS"); f.clock.advance(Duration.ofMinutes(1)); f.depart(visit); require(f.exit(visit, "AUTO").gateAllowed(), "transport exit"); }
        require(f.service.getMembershipCharges("PASS").size() == 1, "same month charged once");
        money(f.service.getMembershipCharges("PASS").getFirst().amount(), "300");
        f.clock.advance(Duration.ofDays(31)); var next = f.park("PASS-NEXT", UserCategory.PROFESSIONAL_TRANSPORT, "PASS");
        f.service.getBillingQuote(next.id()); require(f.service.getMembershipCharges("PASS").size() == 2, "new UTC month charged once; quote adds nothing");
    }
    private static void restoredPlateCase() {
        var f = new Fixture();
        var visit = f.park("RESTORED-CASE", UserCategory.OCCASIONAL, null);
        // Old device snapshots may retain the original recognition's lowercase spelling.
        f.hardware.reportSpaceStatus(new DeviceSpaceStatus(visit.actualSpaceId(), true, true, "restored-case"));
        f.clock.advance(Duration.ofMinutes(1));
        f.depart(visit);
        require(f.service.getActiveSessions().getFirst().leftSpaceAt() != null, "restored lowercase device plate can depart");
    }
    private static void missingMonthlyRate() {
        var clock = new SimulationClock(START);
        var repository = new InMemoryParkingRepository(DemoAirports.mia(), clock);
        var devices = new SimulatedDeviceGateway(); devices.configure(DemoAirports.mia(), clock);
        var tariff = new TariffSettlementPolicy(List.of(
                new TariffSettlementPolicy.Tier(TariffSettlementPolicy.Unit.HOUR, 24, new BigDecimal("10")),
                new TariffSettlementPolicy.Tier(TariffSettlementPolicy.Unit.DAY, 3, new BigDecimal("20")),
                new TariffSettlementPolicy.Tier(TariffSettlementPolicy.Unit.WEEK, 1, new BigDecimal("30"))), BigDecimal.ZERO, (entry, at) -> true);
        var service = new DefaultParkingControlService(repository, new InMemorySnapshotStore(), clock, devices, tariff);
        rejected(() -> service.createMembership(new Membership("NO-RATE", UserCategory.PROFESSIONAL_TRANSPORT, START, null)), "transport membership requires configured monthly fee");
        require(service.getMemberships().isEmpty(), "invalid transport pass never saved");
    }
    /** Observes the device boundary without changing the simulator. 中文：在设备边界统计真实调用，不修改模拟器。 */
    private static final class CountingGateway implements DeviceGateway {
        final SimulatedDeviceGateway delegate; int calls; boolean approve = true;
        /** Wraps the actual simulated hardware. 中文：包装真实模拟设备。 */
        CountingGateway(SimulatedDeviceGateway delegate) { this.delegate = delegate; }
        /** Forwards gate commands. 中文：转发闸机指令。 */
        @Override public void setGateOpen(String id, boolean open) { delegate.setGateOpen(id, open); }
        /** Forwards space commands. 中文：转发车位指令。 */
        @Override public void setSpaceEnabled(String id, boolean enabled) { delegate.setSpaceEnabled(id, enabled); }
        /** Queries sensors. 中文：查询传感器。 */
        @Override public List<DeviceSpaceStatus> querySpaceStatus() { return delegate.querySpaceStatus(); }
        /** Queries health. 中文：查询设备健康。 */
        @Override public List<DeviceSnapshot> queryDevices() { return delegate.queryDevices(); }
        /** Counts a real attempt. 中文：统计真实支付尝试。 */
        @Override public boolean capturePayment(String gate, String method) { calls++; return approve && delegate.capturePayment(gate, method); }
    }
    /** Requires an expected validation failure. 中文：断言预期的校验失败。 */
    private static void rejected(Runnable action, String label) { try { action.run(); throw new AssertionError(label); } catch (IllegalArgumentException expected) { checks++; } }
    /** Checks currency exactly. 中文：精确检查金额。 */
    private static void money(BigDecimal value, String expected) { require(value.compareTo(new BigDecimal(expected)) == 0, "money " + expected + ", got " + value); }
    /** Reports a behavioral assertion. 中文：报告行为断言。 */
    private static void require(boolean value, String label) { checks++; if (!value) throw new AssertionError(label); }
}

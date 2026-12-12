/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import mia.parking.core.DefaultParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Exercises business actions through the actual navigation shell, in memory or an explicit test schema.
 * 中文：通过真实主导航验证业务按钮；数据库模式仅接受独立测试库。
 */
public final class BusinessIntegrationChecks {
    private BusinessIntegrationChecks() { }

    public static void main(String[] args) throws Exception {
        var clock = new SimulationClock(Instant.parse("2026-12-09T10:00:00Z"));
        Path xml = Path.of(args.length > 1 ? args[1] : "config/mia.xml");
        boolean sql = args.length > 0 && !args[0].equals("--memory");
        mia.parking.core.port.ParkingRepository repository;
        mia.parking.core.TariffSettlementPolicy tariff;
        if (sql) {
            var properties = new Properties();
            try (var input = Files.newInputStream(Path.of(args[0]))) { properties.load(input); }
            require(properties.getProperty("jdbc.url", "").matches("jdbc:mysql://[^/]+/[A-Za-z0-9_]+_test(?:\\?.*)?"), "isolated test schema required");
            var jdbc = new JdbcParkingRepository(Path.of(args[0]), clock);
            SiteLayoutImporter.importOnce(jdbc, xml);
            repository = jdbc; tariff = jdbc.loadTariff();
        } else {
            var memory = new InMemoryParkingRepository(xml.getFileName().toString().equals("regional.xml") ? DemoAirports.regional() : DemoAirports.mia(), clock);
            repository = memory; tariff = SiteLayoutImporter.offlineTariff(xml, memory);
        }
        var devices = new CountingHardware();
        var layout = repository.loadAirportLayout(); devices.configure(layout, clock);
        var service = new DefaultParkingControlService(repository, new InMemorySnapshotStore(), clock, devices, tariff);
        try (var simulator = new ScenarioSimulator(service, devices, clock)) {
            AtomicReference<ControlCenterView> reference = new AtomicReference<>();
            edt(() -> reference.set(new ControlCenterView(service, devices, clock, simulator)));
            var view = reference.get();
            try {
                awaitPages(view);
                require(service.isPersistent() == sql, "actual storage mode");
                edt(() -> {
                    var selector=(JComboBox<?>)find(view,"header.language");
                    require(view.currentLanguage()==UiLanguage.ENGLISH&&selector.getSelectedItem()==UiLanguage.ENGLISH,"default language and selection are English");
                    require(selector.getItemAt(0)==UiLanguage.ENGLISH&&selector.getItemAt(1)==UiLanguage.CHINESE,"stable dropdown choices");
                    var original=page(view,"membershipPanel");selector.setSelectedItem(UiLanguage.ENGLISH);
                    require(original==page(view,"membershipPanel"),"selecting current language does not rebuild pages");
                });
                String id = "UI-" + UUID.randomUUID().toString().substring(0, 8);
                navigate(view, "users"); awaitPages(view);
                var users = page(view, "membershipPanel");
                edt(() -> { input(users, "membership.id").setText(id); button(users, "membership.save").doClick(); });
                awaitPages(view);
                require(service.getMemberships().stream().anyMatch(m -> m.id().equals(id)), "main navigation saves actual membership");
                edt(() -> {
                    input(users, "membership.search").setText(id);
                    button(users, "membership.filter.apply").doClick();
                    var table = (JTable) find(users, "membership.table");
                    table.getRowSorter().toggleSortOrder(0); table.setRowSelectionInterval(0, 0);
                    button(users, "membership.toggle").doClick();
                }); awaitPages(view);
                require(service.getMemberships().stream().anyMatch(m -> m.id().equals(id) && !m.enabled()), "sorted selected membership disabled");
                edt(() -> { button(users, "membership.new").doClick(); input(users, "membership.id").setText("UNSAVED"); });
                edt(() -> ((JComboBox<?>)find(view,"header.language")).setSelectedItem(UiLanguage.CHINESE)); awaitPages(view);
                edt(() -> {
                    require(view.currentModule().equals("users"),"dropdown retains selected page");
                    require(input(page(view,"membershipPanel"),"membership.id").getText().equals("UNSAVED"),"Chinese selection retains draft");
                    ((JComboBox<?>)find(view,"header.language")).setSelectedItem(UiLanguage.ENGLISH);
                }); awaitPages(view);
                edt(() -> {
                    require(users.disposed, "old language page disposed");
                    require(input(page(view, "membershipPanel"), "membership.id").getText().equals("UNSAVED"), "shell language change preserves editor draft");
                    checkSpeedSelectors(view, UiLanguage.ENGLISH);
                });
                edt(() -> view.restorePresentation(UiLanguage.CHINESE, "spaces")); awaitPages(view);
                edt(() -> {
                    checkSpeedSelectors(view, UiLanguage.CHINESE);
                    require(components(view).stream().anyMatch(OperationsTable.class::isInstance), "other contributor's grouped occupancy table retained");
                });
                var entry = simulator.registerVehicle(new EntryRequest("ui-" + UUID.randomUUID().toString().substring(0, 8), "CAR", UserCategory.OCCASIONAL, null,
                        layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(), null,
                        layout.terminals().getFirst().id(), null, Duration.ofHours(3), false, false));
                require(entry.accepted() && simulator.confirmArrival(entry.sessionId()), "UI visit parked");
                clock.advance(Duration.ofMinutes(90));
                require(simulator.departVehicle(entry.sessionId()) && simulator.arriveAtExit(entry.sessionId()), "UI visit reaches exit");
                navigate(view, "fees"); awaitPages(view);
                var fees = page(view, "settlementPanel");
                require(devices.attempts == 0, "navigation and quote never capture payment");
                devices.approve = false;
                edt(() -> button(fees, "fees.settle").doClick()); awaitPages(view);
                require(devices.attempts == 1 && service.getActiveSessions().stream().anyMatch(s -> s.id().equals(entry.sessionId())), "single failed capture retains visit");
                devices.approve = true;
                edt(() -> button(fees, "fees.settle").doClick()); awaitPages(view);
                require(devices.attempts == 2 && simulator.activeTrips().isEmpty(), "retry captures once and ends simulator trip");
                require(service.getSettlements(clock.now().minus(Duration.ofDays(1)), clock.now().plusSeconds(1)).stream()
                        .filter(r -> r.result().sessionId().equals(entry.sessionId())).count() == 2, "one receipt per failed and successful attempt");
                require(!simulator.payAndExit(entry.sessionId(), layout.gates().stream().filter(AirportLayout.Gate::exitAllowed).findFirst().orElseThrow().id(), "CARD").gateAllowed()
                        && devices.attempts == 2, "repeat exit never captures again");
                if (sql) {
                    var reopened = new JdbcParkingRepository(Path.of(args[0]), clock);
                    require(reopened.loadMemberships().stream().anyMatch(m -> m.id().equals(id) && !m.enabled()), "UI membership edit persists after reopening repository");
                }
            } finally { edt(view::stop); }
            require(page(view, "membershipPanel").disposed && page(view, "settlementPanel").disposed, "shutdown disposes business pages");
        }
        System.out.println("PASS: shell navigation, membership save/toggle, drafts, speed labels, grouped occupancy, single capture/retry and shutdown (" + (sql ? "MySQL" : "memory") + ", " + layout.id() + ")");
    }

    private static final class CountingHardware extends SimulatedDeviceGateway {
        int attempts; boolean approve = true;
        @Override public synchronized boolean capturePayment(String gate, String method) {
            attempts++; return approve && super.capturePayment(gate, method);
        }
    }
    private static void checkSpeedSelectors(ControlCenterView view, UiLanguage language) {
        int count = 0;
        for (Component component : components(view)) if (component instanceof JComboBox<?> combo && combo.getItemCount() == 3 && Integer.valueOf(12).equals(combo.getItemAt(2))) {
            @SuppressWarnings("unchecked") JComboBox<Integer> speed = (JComboBox<Integer>) combo;
            JLabel label = (JLabel) speed.getRenderer().getListCellRendererComponent(new JList<Integer>(), 12, 2, false, false);
            require(label.getText().equals(language == UiLanguage.CHINESE ? "12× 快进" : "12× Fast forward"), "localized speed label");
            speed.setSelectedItem(4); require(speed.getSelectedItem().equals(4), "speed model retains integer values");
            count++;
        }
        require(count == 2, "both speed selectors restored");
    }
    @SuppressWarnings("unchecked") private static void navigate(ControlCenterView view, String name) throws Exception {
        edt(() -> { try { var field = ControlCenterView.class.getDeclaredField("navigationButtons"); field.setAccessible(true);
            ((Map<String, JButton>) field.get(view)).get(name).doClick(0);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); } });
    }
    private static BusinessPanel page(ControlCenterView view, String name) {
        try { Field field = ControlCenterView.class.getDeclaredField(name); field.setAccessible(true); return (BusinessPanel) field.get(view); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static void awaitPages(ControlCenterView view) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            AtomicReference<Boolean> idle = new AtomicReference<>(false);
            edt(() -> idle.set(!page(view, "membershipPanel").busy && !page(view, "settlementPanel").busy));
            if (idle.get()) return; Thread.sleep(25);
        }
        throw new AssertionError("Shell business workers timed out");
    }
    private static List<Component> components(Container root) {
        var result = new java.util.ArrayList<Component>();
        for (var child : root.getComponents()) { result.add(child); if (child instanceof Container container) result.addAll(components(container)); }
        return result;
    }
    private static Component find(Container root, String name) { return components(root).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow(); }
    private static JTextField input(Container root, String name) { return (JTextField) find(root, name); }
    private static JButton button(Container root, String name) { return (JButton) find(root, name); }
    private static void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

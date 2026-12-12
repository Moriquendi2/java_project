/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import mia.parking.core.DefaultParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Exercises real asynchronous page actions and renders both languages.
 * 中文：操作真实后台任务和页面按钮，渲染中英文及两种窗口尺寸。
 */
public final class BusinessViewChecks {
    /** Utility entry. 中文：测试入口不创建实例。 */
    private BusinessViewChecks() { }
    /** Checks the user and settlement pages on the EDT, awaiting workers outside it. 中文：在 EDT 操作界面，在外部等待后台完成。 */
    public static void main(String[] args) throws Exception {
        var clock = new SimulationClock(Instant.parse("2026-12-09T08:00:00Z"));
        var layout = DemoAirports.mia(); var repository = new InMemoryParkingRepository(layout, clock);
        var policy = SiteLayoutImporter.offlineTariff(Path.of("config/mia.xml"), repository);
        var devices = new SimulatedDeviceGateway(); devices.configure(layout, clock);
        var service = new DefaultParkingControlService(repository, new InMemorySnapshotStore(), clock, devices, policy);
        try (var simulator = new ScenarioSimulator(service, devices, clock)) {
            AtomicReference<MembershipPanel> users = new AtomicReference<>();
            edt(() -> users.set(new MembershipPanel(service, clock, UiLanguage.CHINESE, null))); await(users.get());
            edt(() -> {
                field(users.get(), "membership.id").setText("UI-MEMBER");
                button(users.get(), "membership.save").doClick();
            }); await(users.get());
            require(service.getMemberships().stream().anyMatch(m -> m.id().equals("UI-MEMBER")), "save button creates actual membership");
            edt(() -> {
                button(users.get(), "membership.new").doClick(); field(users.get(), "membership.id").setText("UNSAVED-DRAFT"); users.get().refreshData();
            }); await(users.get());
            edt(() -> require(field(users.get(), "membership.id").getText().equals("UNSAVED-DRAFT"), "refresh preserves draft"));
            edt(() -> {
                var state = users.get().state(); users.get().disposePage();
                users.set(new MembershipPanel(service, clock, UiLanguage.ENGLISH, state));
            }); await(users.get());
            edt(() -> {
                require(field(users.get(), "membership.id").getText().equals("UNSAVED-DRAFT"), "language switch preserves draft");
                JTable table = table(users.get(), "membership.table");
                for (int row = 0; row < table.getRowCount(); row++) if (table.getValueAt(row, 0).equals("UI-MEMBER")) table.setRowSelectionInterval(row, row);
                button(users.get(), "membership.toggle").doClick();
            }); await(users.get());
            require(service.getMemberships().stream().anyMatch(m -> m.id().equals("UI-MEMBER") && !m.enabled()), "toggle button disables actual membership");
            EntryResult entry = simulator.registerVehicle(new EntryRequest("UI-RECEIPT", "CAR", UserCategory.OCCASIONAL, null,
                    layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(), null,
                    layout.terminals().getFirst().id(), null, Duration.ofHours(3), false, false));
            require(entry.accepted() && simulator.confirmArrival(entry.sessionId()), "UI fixture parked");
            clock.advance(Duration.ofMinutes(90)); require(simulator.departVehicle(entry.sessionId()) && simulator.arriveAtExit(entry.sessionId()), "UI fixture at exit");
            AtomicReference<SettlementPanel> fees = new AtomicReference<>();
            edt(() -> fees.set(new SettlementPanel(service, devices, clock, simulator, UiLanguage.CHINESE, null))); await(fees.get());
            edt(() -> {
                require(table(fees.get(), "fees.sessions").getRowCount() == 1, "active quote row shown");
                require(button(fees.get(), "fees.settle").isEnabled(), "ready visit can settle");
                render(fees.get(), 1360, 850, "business-fees-zh");
                button(fees.get(), "fees.settle").doClick();
            }); await(fees.get());
            require(service.getActiveSessions().isEmpty() && simulator.activeTrips().isEmpty(), "settlement clears core and simulator");
            edt(() -> require(table(fees.get(), "fees.history").getRowCount() == 1, "receipt shown after settlement"));
            for (var language : UiLanguage.values()) {
                edt(() -> {
                    fees.get().disposePage(); fees.set(new SettlementPanel(service, devices, clock, simulator, language, fees.get().state()));
                    var state = users.get().state(); users.get().disposePage(); users.set(new MembershipPanel(service, clock, language, state));
                }); await(fees.get()); await(users.get());
                edt(() -> {
                    for (int width : new int[]{1360, 1080}) {
                        render(fees.get(), width, width == 1360 ? 850 : 700, "business-fees-" + language + "-" + width);
                        render(users.get(), width, width == 1360 ? 850 : 700, "business-users-" + language + "-" + width);
                    }
                });
            }
            edt(() -> { fees.get().disposePage(); users.get().disposePage(); });
        }
        System.out.println("PASS: membership create/toggle, draft retention, fee settlement, simulator sync and bilingual business page renders");
    }
    /** Waits without blocking Swing. 中文：不阻塞 Swing 地等待后台任务。 */
    private static void await(BusinessPanel panel) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            AtomicReference<Boolean> idle = new AtomicReference<>(false); edt(() -> idle.set(!panel.busy));
            if (idle.get()) return; Thread.sleep(20);
        }
        throw new AssertionError("Business page worker timed out");
    }
    /** Executes one operation on Swing. 中文：在 Swing 线程执行一次操作。 */
    private static void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    /** Finds a named input. 中文：寻找命名输入框。 */
    private static JTextField field(Container root, String name) { return (JTextField) find(root, name); }
    /** Finds a named button. 中文：寻找命名按钮。 */
    private static JButton button(Container root, String name) { return (JButton) find(root, name); }
    /** Finds a named table. 中文：寻找命名表格。 */
    private static JTable table(Container root, String name) { return (JTable) find(root, name); }
    /** Resolves an actual component rather than mirroring its implementation. 中文：定位真实控件。 */
    private static Component find(Container root, String name) {
        for (var component : root.getComponents()) {
            if (name.equals(component.getName())) return component;
            if (component instanceof Container child) { var result = find(child, name); if (result != null) return result; }
        }
        return null;
    }
    /** Renders through a scroll viewport at the supported size. 中文：通过滚动视口渲染支持的窗口尺寸。 */
    private static void render(JPanel panel, int width, int height, String name) {
        try {
            var viewport = new JScrollPane(panel); viewport.setSize(width, height); layout(viewport);
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB); var graphics = image.createGraphics();
            viewport.paint(graphics); graphics.dispose(); Files.createDirectories(Path.of("out/checks"));
            ImageIO.write(image, "png", Path.of("out/checks", name + ".png").toFile());
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    /** Lays out nested components. 中文：布局嵌套组件。 */
    private static void layout(Container root) { root.doLayout(); for (var child : root.getComponents()) if (child instanceof Container container) layout(container); }
    /** Reports one user-visible condition. 中文：检查可见行为。 */
    private static void require(boolean value, String label) { if (!value) throw new AssertionError(label); }
}

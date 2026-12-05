/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.app;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import mia.parking.core.DemoParkingControlService;
import mia.parking.core.ParkingControlService;
import mia.parking.core.port.DeviceSpaceStatus;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.core.domain.AirportLayout;
import mia.parking.simulation.scenario.DemoAirports;
import mia.parking.simulation.scenario.ScenarioSimulator;
import mia.parking.ui.ControlCenterView;
import mia.parking.ui.UiLanguage;

/** Composition root for the native, in-memory C-module demonstration.
 * 中文：装配原生桌面 C 模块演示；XML、正式计费和 JDBC 集成由对应模块继续完成。
 */
public final class ParkingApplication {
    private final JFrame frame = new JFrame("MIA Parking · 停车运营中心");
    private final SimulationClock clock = new SimulationClock();
    private ScenarioSimulator simulator;
    private ParkingControlService service;
    private ControlCenterView view;

    /** Assembles the initial MIA layout and owns component lifecycles. 中文：装配默认 MIA 布局并管理组件生命周期。 */
    private ParkingApplication(AirportLayout initialLayout) {
        install(initialLayout, UiLanguage.CHINESE, "dashboard");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            /** Releases timers and simulation threads. 中文：关闭窗口时释放定时器和仿真线程。 */
            @Override public void windowClosing(WindowEvent event) { view.stop(); simulator.close(); }
        });
        frame.setMinimumSize(new Dimension(1080, 700));
        frame.setSize(1360, 850);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    /** Validates runtime idleness, then installs a complete new demonstration context.
     * 中文：确认无活动会话后替换完整演示上下文，不保留旧布局的历史数据。
     */
    private void install(AirportLayout layout, UiLanguage language, String module) {
        if (simulator != null && (simulator.isRunning() || service.getDashboardSnapshot().activeSessions() != 0)) {
            throw new IllegalStateException("Pause and finish all active sessions before changing the layout.");
        }
        if (simulator != null) { simulator.close(); view.stop(); }
        InMemoryParkingRepository repository = new InMemoryParkingRepository(layout, clock);
        SimulatedDeviceGateway devices = new SimulatedDeviceGateway();
        layout.spaces().forEach(space -> devices.reportSpaceStatus(new DeviceSpaceStatus(space.id(), true, false, null)));
        service = new DemoParkingControlService(repository, new InMemorySnapshotStore(), clock, devices);
        simulator = new ScenarioSimulator(service, devices, clock, layout);
        view = new ControlCenterView(service, devices, clock, simulator);
        view.configureLayoutEditor(next -> install(next, view.currentLanguage(), view.currentModule()));
        view.restorePresentation(language, module);
        frame.setTitle(layout.name()+" · Parking Operations");
        frame.setContentPane(view);
        frame.revalidate();
        frame.repaint();
    }

    /** Starts Swing on its event thread. 中文：在 Swing 事件线程启动桌面应用。 */
    public static void main(String[] args) {
        AirportLayout layout = args.length == 0 ? DemoAirports.mia() : switch (args[0]) {
            case "--demo-airport=regional" -> DemoAirports.regional();
            case "--demo-airport=mia" -> DemoAirports.mia();
            default -> throw new IllegalArgumentException("Use --demo-airport=mia or --demo-airport=regional.");
        };
        SwingUtilities.invokeLater(() -> new ParkingApplication(layout));
    }
}

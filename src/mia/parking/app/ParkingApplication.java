/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.app;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.infrastructure.persistence.JdbcParkingRepository;
import mia.parking.infrastructure.persistence.SiteLayoutImporter;
import mia.parking.core.domain.AirportLayout;
import mia.parking.simulation.scenario.DemoAirports;
import mia.parking.ui.ControlCenterView;
import mia.parking.ui.UiLanguage;

/** Native Swing composition root for the integrated A/C demonstration.
 * 中文：A/C 集成演示的原生 Swing 装配入口。
 */
public final class ParkingApplication {
    private final JFrame frame = new JFrame("MIA Parking · 停车运营中心");
    private final SimulationClock clock = new SimulationClock();
    private final Path dataDirectory;
    private final JdbcParkingRepository database;
    private ParkingRuntime runtime;
    private ControlCenterView view;

    /** Installs the airport and owns the native window lifecycle.
     * 中文：装配机场并管理原生窗口生命周期。
     */
    private ParkingApplication(AirportLayout initialLayout, Path dataDirectory, Path mysqlConfig, Path site) {
        this.dataDirectory = dataDirectory;
        database = mysqlConfig == null ? null : new JdbcParkingRepository(mysqlConfig, clock);
        if (database != null) {
            SiteLayoutImporter.importOnce(database, site);
            initialLayout = database.loadAirportLayout();
        }
        install(initialLayout, UiLanguage.CHINESE, "dashboard", true);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            /** Stops timers and saves a final checkpoint. 中文：停止计时器并保存最终检查点。 */
            @Override public void windowClosing(WindowEvent event) { view.stop(); runtime.close(); }
        });
        frame.setMinimumSize(new Dimension(1080, 700));
        frame.setSize(1360, 850);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    /** Replaces an idle layout while retaining language and the selected page.
     * 中文：空闲时替换布局，保留语言和当前页面。
     */
    private void install(AirportLayout layout, UiLanguage language, String module, boolean startup) {
        if (runtime != null && (runtime.simulator().isRunning() || !runtime.service().getActiveSessions().isEmpty()))
            throw new IllegalStateException("Pause and finish all active sessions before changing the layout.");
        if (runtime != null) { view.stop(); runtime.close(); }
        runtime = new ParkingRuntime(layout, dataDirectory, startup, clock, database);
        view = new ControlCenterView(runtime.service(), runtime.devices(), clock, runtime.simulator());
        if (database == null) {
            view.configureLayoutEditor(next -> install(next, view.currentLanguage(), view.currentModule(), false));
        }
        view.restorePresentation(language, module);
        frame.setTitle(runtime.layout().name() + " · Parking Operations");
        frame.setContentPane(view);
        frame.revalidate(); frame.repaint();
    }

    /** Starts Swing on its event thread and accepts an optional separate checkpoint directory.
     * 中文：在 Swing 事件线程启动，并允许指定独立检查点目录。
     */
    public static void main(String[] args) {
        AirportLayout selected = DemoAirports.mia();
        Path directory = applicationDirectory().resolve("files").resolve("runtime");
        Path mysqlConfig = null;
        Path site = applicationDirectory().resolve("files").resolve("mia.xml");
        for (String argument : args) {
            if (argument.equals("--demo-airport=regional")) selected = DemoAirports.regional();
            else if (argument.equals("--demo-airport=mia")) selected = DemoAirports.mia();
            else if (argument.startsWith("--data-dir=")) directory = Path.of(argument.substring("--data-dir=".length())).toAbsolutePath();
            else if (argument.equals("--mysql")) mysqlConfig = applicationDirectory().resolve("files").resolve("database.properties");
            else if (argument.startsWith("--mysql-config=")) mysqlConfig = Path.of(argument.substring("--mysql-config=".length())).toAbsolutePath();
            else if (argument.startsWith("--site=")) site = Path.of(argument.substring("--site=".length())).toAbsolutePath();
            else throw new IllegalArgumentException("Use --demo-airport=mia|regional or --mysql [--site=PATH], optionally --data-dir=PATH.");
        }
        AirportLayout layout = selected;
        Path dataDirectory = directory;
        Path databaseConfig = mysqlConfig;
        Path siteFile = site;
        SwingUtilities.invokeLater(() -> {
            try { new ParkingApplication(layout, dataDirectory, databaseConfig, siteFile); }
            catch (RuntimeException failure) {
                failure.printStackTrace();
                javax.swing.JOptionPane.showMessageDialog(null, failure.getMessage(), "Parking startup failed", javax.swing.JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    /** Locates runtime files relative to the JAR/project rather than the caller's directory.
     * 中文：从 JAR 或项目目录定位运行文件，避免依赖调用者的工作目录。
     */
    static Path applicationDirectory() {
        try {
            Path code = Path.of(ParkingApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return java.nio.file.Files.isRegularFile(code) ? code.getParent()
                    : code.getFileName().toString().equals("checks") ? code.getParent().getParent()
                    : code.getFileName().toString().equals("out") ? code.getParent() : code;
        } catch (java.net.URISyntaxException failure) { throw new IllegalStateException("Cannot locate application files.", failure); }
    }
}

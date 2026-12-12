/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.app;

import java.awt.Frame;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import javax.swing.SwingUtilities;
import mia.parking.infrastructure.config.ApplicationPaths;

/** Probes the actual classpath or starts and closes a real native application window.
 * 中文：检查实际类路径，或启动并正常关闭真实桌面应用窗口。
 */
public final class StartupChecks {
    /** Utility class. 中文：测试入口不创建实例。 */
    private StartupChecks() { }

    /** Use --window followed by application arguments only in an isolated test JVM.
     * 中文：--window 后传应用参数；窗口验证只在独立测试 JVM 中运行。
     */
    public static void main(String[] args) throws Exception {
        var expected = args.length == 2 && args[0].equals("--paths")
                ? java.nio.file.Path.of(args[1]).toAbsolutePath().normalize() : ApplicationPaths.root();
        if (!ParkingApplication.applicationDirectory().equals(expected))
            throw new AssertionError("Wrong startup root: " + ParkingApplication.applicationDirectory() + "; expected " + expected);
        if (!ApplicationPaths.resource("mia.xml").equals(expected.resolve("config/mia.xml")))
            throw new AssertionError("Wrong default XML path");
        if (!java.nio.file.Files.isRegularFile(ParkingApplication.applicationDirectory().resolve("config/mia.xml")))
            throw new AssertionError("Startup cannot find MIA XML");
        if (args.length == 2 && args[0].equals("--paths")) {
            System.out.println("PASS: actual startup root and XML from " + expected);
            return;
        }
        System.out.println("ROOT: " + ApplicationPaths.root());
        Class.forName("com.mysql.cj.jdbc.Driver");
        System.out.println("PASS: JDBC driver available on actual classpath");
        if (args.length == 0 || args[0].equals("--probe")) return;
        if (!args[0].equals("--window")) throw new IllegalArgumentException("Use --probe or --window [application args]");
        Thread watchdog = new Thread(() -> {
            try { Thread.sleep(30000); }
            catch (InterruptedException done) { return; }
            System.err.println("FAIL: native startup or shutdown timed out");
            System.exit(2);
        }, "startup-check-timeout");
        watchdog.setDaemon(true);
        watchdog.start();
        ParkingApplication.main(Arrays.copyOfRange(args, 1, args.length));
        SwingUtilities.invokeAndWait(() -> {
            Frame frame = Arrays.stream(Frame.getFrames()).filter(Frame::isShowing)
                    .filter(candidate -> candidate.getTitle().endsWith(" · Parking Operations"))
                    .findFirst().orElseThrow(() -> new AssertionError("Parking window did not become visible"));
            System.out.println("PASS: native window visible: " + frame.getTitle());
            if (!(frame instanceof javax.swing.JFrame window)
                    || !(window.getContentPane() instanceof mia.parking.ui.ControlCenterView view)
                    || view.currentLanguage() != mia.parking.ui.UiLanguage.ENGLISH)
                throw new AssertionError("Native startup must default to English");
            System.out.println("PASS: native startup defaults to English");
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
        });
    }
}

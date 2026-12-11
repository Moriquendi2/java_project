/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.*;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.RecoveryStatus;

/** Native backup status and manual checkpoint control for the A-module recovery flow.
 * 中文：A 模块恢复流程的原生备份状态和手动检查点操作页。
 */
final class RecoveryPanel extends JPanel {
    private final ParkingControlService service;
    private final UiLanguage language;
    private final JLabel saved = new JLabel(), restored = new JLabel(), sessions = new JLabel(), error = new JLabel();
    private final JTextArea storage = new JTextArea();

    /** Builds a console in the current run's language. 中文：按本次运行的语言构建控制台。 */
    RecoveryPanel(ParkingControlService service, UiLanguage language) {
        this.service = service; this.language = language;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(UiTheme.BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(28, 30, 28, 30));
        JLabel title = new JLabel(t("备份与恢复", "Backup & Recovery"));
        title.setFont(new Font(UiTheme.FONT_FAMILY, Font.BOLD, 24));
        add(title); add(Box.createVerticalStrut(20));
        for (JLabel label : new JLabel[]{saved, restored, sessions, error}) {
            label.setFont(new Font(UiTheme.FONT_FAMILY, Font.PLAIN, 14));
            label.setAlignmentX(LEFT_ALIGNMENT); add(label); add(Box.createVerticalStrut(12));
        }
        error.setForeground(UiTheme.RED);
        storage.setEditable(false); storage.setLineWrap(true); storage.setWrapStyleWord(true);
        storage.setBackground(UiTheme.BACKGROUND); storage.setFont(new Font(UiTheme.FONT_FAMILY, Font.PLAIN, 12));
        storage.setMaximumSize(new Dimension(Integer.MAX_VALUE, 65)); storage.setAlignmentX(LEFT_ALIGNMENT);
        add(storage); add(Box.createVerticalStrut(16));
        JButton save = new UiButton(t("立即保存检查点", "Save checkpoint now"));
        save.setName("backup.save");
        save.addActionListener(event -> {
            save.setEnabled(false);
            new SwingWorker<Void, Void>() {
                /** Writes off the event thread. 中文：在事件线程之外写入快照。 */
                @Override protected Void doInBackground() { service.saveSnapshot(); return null; }
                /** Restores the button and shows the saved status or error. 中文：恢复按钮并显示状态或错误。 */
                @Override protected void done() {
                    save.setEnabled(true);
                    try { get(); } catch (Exception failure) {
                        JOptionPane.showMessageDialog(RecoveryPanel.this, failure.getCause() == null
                                ? failure.getMessage() : failure.getCause().getMessage(),
                                t("检查点保存失败", "Checkpoint failed"), JOptionPane.ERROR_MESSAGE);
                    }
                    refreshStatus();
                }
            }.execute();
        });
        add(save); add(Box.createVerticalStrut(20));
        JTextArea help = new JTextArea(service.isPersistent()?t(
                "MySQL 模式从已提交的停车、结算和账单记录恢复，不用旧缓存覆盖数据库。模拟现场使用独立设备文件保存，重启时与业务状态核对。请沿用同一机场及数据目录。\n\n发现占用、车牌或设备状态冲突时，保留会话并停用相关车位、发布告警；核实设备和车辆后人工恢复。重启及自检通过不会自动启用车位。自动车流保持暂停。",
                "MySQL restores committed visits, settlements and monthly bills; old cache data never overwrites the database. Independent simulated device evidence is compared with business records on restart. Keep the same airport and data directory.\n\nConflicting occupancy, plates or device states retain visits, disable affected spaces and raise alerts. Inspect the vehicle and devices before manually enabling a space. Restart or a passed self-test never enables spaces automatically. Traffic remains paused."):t(
                "运行缓存每 5 秒自动保存一次，窗口正常关闭时再保存一次。强制结束 JVM 后，使用同一机场和数据目录重启，即会恢复最后一个完整检查点。最近一次检查点之后的操作可能需要重做。\n\n恢复后的车辆可在“车辆出入场”页面继续手动推进；自动车流保持暂停。设备报告与缓存冲突时，相关车位会停用并发布告警，请先核实传感器和车辆。",
                "The running cache is saved every 5 seconds and again on normal window close. After terminating the JVM, restart with the same airport and data directory to restore the last complete checkpoint. Actions after that checkpoint may need repeating.\n\nContinue restored vehicles manually on Vehicle Flow; automatic traffic remains paused. A device/cache discrepancy disables the space and raises an alert for inspection."));
        help.setEditable(false); help.setLineWrap(true); help.setWrapStyleWord(true);
        help.setBackground(UiTheme.BACKGROUND); help.setFont(new Font(UiTheme.FONT_FAMILY, Font.PLAIN, 14));
        help.setAlignmentX(LEFT_ALIGNMENT); add(help);
        refreshStatus();
    }

    /** Updates labels without rebuilding controls or changing scroll position.
     * 中文：只刷新文本，不重建控件或改变滚动位置。
     */
    void refreshStatus() {
        RecoveryStatus status = service.getRecoveryStatus();
        saved.setText(t("最近保存：", "Last saved: ") + time(status.lastSavedAt()));
        restored.setText(t("本次启动恢复时间：", "Restored at: ") + time(status.restoredAt()));
        sessions.setText(t("启动时恢复的未结束会话：", "Unfinished visits restored at startup: ") + status.restoredSessions());
        storage.setText(t("检查点文件：", "Checkpoint: ") + status.storage());
        error.setText(status.lastError() == null ? t("备份状态正常", "Backup status OK") : status.lastError());
        error.setForeground(status.lastError() == null ? UiTheme.GREEN : UiTheme.RED);
    }

    /** Formats checkpoint timestamps in the operator's local time. 中文：用操作员本地时间格式显示检查点时间。 */
    private String time(Instant instant) {
        return instant == null ? t("尚无记录", "No record yet") : DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault()).format(instant);
    }
    /** Selects the current language. 中文：选择当前语言文案。 */
    private String t(String chinese, String english) { return language == UiLanguage.CHINESE ? chinese : english; }
}

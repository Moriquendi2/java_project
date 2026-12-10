/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.OccupancyPoint;
import mia.parking.core.domain.ParkingStatistics;
import mia.parking.core.port.Clock;

/** Service-backed reporting for the configured memory or JDBC repository.
 * 中文：通过业务服务展示实际配置的内存或 JDBC 历史统计。
 */
final class StatisticsPanel extends JPanel {
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private final ParkingControlService service;
    private final Clock clock;
    private final UiLanguage language;
    private final JTextField from = new JTextField(16);
    private final JTextField to = new JTextField(16);
    private final JComboBox<String> grouping = new JComboBox<>(new String[]{"day", "month"});
    private final JLabel summary = new JLabel();
    private final JLabel feedback = new JLabel(" ");
    private final DefaultTableModel visits;
    private final Chart chart = new Chart();
    private ParkingStatistics statistics;

    /** Preserves query controls across language changes. 中文：保存语言切换时的查询条件。 */
    record State(String from, String to, String grouping) { }

    /** Constructs filters, occupancy chart, and daily/monthly attendance table. 中文：构建查询、占用率曲线和日/月航站楼访问量表。 */
    StatisticsPanel(ParkingControlService service, Clock clock, UiLanguage language, State previous) {
        this.service = service;
        this.clock = clock;
        this.language = language;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(UiTheme.BACKGROUND);
        setBorder(javax.swing.BorderFactory.createEmptyBorder(20, 24, 24, 24));
        JLabel title = new JLabel(text("stats.title"));
        title.setFont(new java.awt.Font(UiTheme.FONT_FAMILY, java.awt.Font.BOLD, 24));
        title.setForeground(UiTheme.INK);
        title.setAlignmentX(LEFT_ALIGNMENT);
        add(title);
        add(Box.createVerticalStrut(8));
        JLabel note = new JLabel(service.isPersistent() ? (language == UiLanguage.CHINESE
                ? "MySQL 历史数据 · 占用按实际停车区间计算，日期使用本机时区。"
                : "MySQL history · Occupancy uses actual parked intervals; dates use local time.") : text("stats.note"));
        note.setForeground(UiTheme.MUTED);
        note.setAlignmentX(LEFT_ALIGNMENT);
        add(note);
        add(Box.createVerticalStrut(16));
        from.setText(previous == null ? INPUT.format(clock.now().atZone(ZoneId.systemDefault()).minusHours(24)) : previous.from());
        to.setText(previous == null ? "" : previous.to());
        grouping.setSelectedItem(previous == null ? "day" : previous.grouping());
        grouping.setRenderer((list, item, index, selected, focus) -> new javax.swing.DefaultListCellRenderer()
                .getListCellRendererComponent(list, text("stats." + item), index, selected, focus));
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        filters.setBackground(UiTheme.SURFACE);
        filters.setAlignmentX(LEFT_ALIGNMENT);
        filters.add(new JLabel(text("stats.from")));
        filters.add(from);
        filters.add(new JLabel(text("stats.to")));
        filters.add(to);
        JButton query = new JButton(text("stats.query"));
        query.addActionListener(event -> refreshData());
        filters.add(query);
        filters.setMaximumSize(new Dimension(Integer.MAX_VALUE, 58));
        add(filters);
        feedback.setForeground(UiTheme.RED);
        feedback.setAlignmentX(LEFT_ALIGNMENT);
        add(feedback);
        summary.setAlignmentX(LEFT_ALIGNMENT);
        summary.setForeground(UiTheme.INK);
        summary.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 0, 14, 0));
        add(summary);
        chart.setBackground(UiTheme.SURFACE);
        chart.setPreferredSize(new Dimension(900, 285));
        chart.setMaximumSize(new Dimension(Integer.MAX_VALUE, 285));
        chart.setAlignmentX(LEFT_ALIGNMENT);
        add(chart);
        add(Box.createVerticalStrut(16));
        JPanel attendance = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        attendance.setOpaque(false);
        attendance.setAlignmentX(LEFT_ALIGNMENT);
        attendance.add(new JLabel(text("stats.visits")));
        attendance.add(grouping);
        grouping.addActionListener(event -> updateVisits());
        attendance.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        add(attendance);
        visits = new DefaultTableModel(new Object[]{text("stats.period"), text("detail.terminal"), text("stats.count")}, 0) {
            /** Makes report rows read-only. 中文：统计结果不可直接编辑。 */
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(visits);
        table.setRowHeight(28);
        table.setFillsViewportHeight(true);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setPreferredSize(new Dimension(900, 230));
        scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 300));
        scroll.setAlignmentX(LEFT_ALIGNMENT);
        add(scroll);
        refreshData();
    }

    /** Reads controls without changing the active query. 中文：读取当前查询草稿。 */
    State state() { return new State(from.getText(), to.getText(), (String) grouping.getSelectedItem()); }

    /** Queries the service without rebuilding controls. 中文：查询业务服务且不重建编辑控件。 */
    void refreshData() {
        try {
            Instant start = LocalDateTime.parse(from.getText().trim(), INPUT).atZone(ZoneId.systemDefault()).toInstant();
            Instant end = to.getText().isBlank() ? clock.now().plusNanos(1)
                    : LocalDateTime.parse(to.getText().trim(), INPUT).atZone(ZoneId.systemDefault()).toInstant();
            statistics = service.getStatistics(start, end);
            feedback.setText(" ");
            summary.setText(text("stats.summary").formatted(statistics.completedSessions(),
                    statistics.averageOccupancyPercent(), statistics.averageEntryToSpace().toSeconds() / 60.0,
                    statistics.averageSpaceToExit().toSeconds() / 60.0));
            updateVisits();
            chart.repaint();
        } catch (java.time.DateTimeException | IllegalArgumentException failure) {
            statistics = null;
            summary.setText(" ");
            visits.setRowCount(0);
            feedback.setText(text("stats.invalid"));
            chart.repaint();
        }
    }

    /** Groups actual terminal visits by the selected calendar period. 中文：按所选日期粒度汇总真实航站楼访问量。 */
    private void updateVisits() {
        if (statistics == null || visits == null) return;
        Map<String, Map<String, Integer>> rows = new TreeMap<>();
        statistics.dailyTerminalVisits().forEach((date, terminals) -> {
            String period = "month".equals(grouping.getSelectedItem()) ? date.toString().substring(0, 7) : date.toString();
            Map<String, Integer> counts = rows.computeIfAbsent(period, key -> new TreeMap<>());
            terminals.forEach((terminal, count) -> counts.merge(terminal, count, Integer::sum));
        });
        visits.setRowCount(0);
        rows.forEach((period, terminals) -> {
            visits.addRow(new Object[]{period, text("stats.total"), terminals.values().stream().mapToInt(Integer::intValue).sum()});
            terminals.forEach((terminal, count) -> visits.addRow(new Object[]{period, terminal, count}));
        });
        if (rows.isEmpty()) visits.addRow(new Object[]{text("stats.empty"), "—", 0});
    }

    /** Reads page-localized text. 中文：读取页面本地化文案。 */
    private String text(String key) { return UiText.text(language, key); }

    /** Draws actual hourly occupancy; no synthetic history. 中文：绘制真实小时占用率，不生成虚构历史。 */
    private final class Chart extends JPanel {
        /** Initializes native chart focus and description. 中文：设置原生图表的可访问说明。 */
        private Chart() { getAccessibleContext().setAccessibleName(text("stats.chart")); }

        /** Paints axes, total occupancy and every current zone. 中文：绘制坐标轴、全场及各分区曲线。 */
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setFont(new java.awt.Font(UiTheme.FONT_FAMILY, java.awt.Font.PLAIN, 11));
            int left = 48, top = 44, width = getWidth() - 76, height = getHeight() - 83;
            g.setColor(UiTheme.INK);
            g.drawString(text("stats.chart"), left, 22);
            for (int rate = 0; rate <= 100; rate += 25) {
                int y = top + height - height * rate / 100;
                g.setColor(UiTheme.LINE);
                g.drawLine(left, y, left + width, y);
                g.setColor(UiTheme.MUTED);
                g.drawString(rate + "%", 8, y + 4);
            }
            if (statistics == null || statistics.occupancySeries().isEmpty()) {
                g.drawString(text("stats.empty"), left + 12, top + 35);
            } else {
                java.util.List<OccupancyPoint> points = statistics.occupancySeries();
                java.util.List<String> zones = points.getFirst().zonePercents().keySet().stream().sorted().toList();
                Color[] colors = {UiTheme.BLUE, UiTheme.GREEN, UiTheme.AMBER, UiTheme.CYAN};
                for (int line = -1; line < zones.size(); line++) {
                    g.setColor(line < 0 ? UiTheme.INK : colors[line % colors.length]);
                    g.setStroke(new java.awt.BasicStroke(line < 0 ? 2.2f : 1.5f));
                    String zone = line < 0 ? null : zones.get(line);
                    for (int index = 0; index < points.size(); index++) {
                        OccupancyPoint point = points.get(index);
                        double value = zone == null ? point.totalPercent() : point.zonePercents().getOrDefault(zone, 0.0);
                        int x = left + index * width / points.size();
                        int nextX = left + (index + 1) * width / points.size();
                        int y = top + height - (int) (value * height / 100);
                        g.drawLine(x, y, nextX, y);
                        if (index + 1 < points.size()) {
                            OccupancyPoint next = points.get(index + 1);
                            double nextValue = zone == null ? next.totalPercent() : next.zonePercents().getOrDefault(zone, 0.0);
                            g.drawLine(nextX, y, nextX, top + height - (int) (nextValue * height / 100));
                        }
                    }
                    g.drawString(zone == null ? text("stats.total") : zone, left + (line + 1) * 100, getHeight() - 8);
                }
                g.setColor(UiTheme.MUTED);
                g.drawString(INPUT.format(statistics.from().atZone(ZoneId.systemDefault())), left, top + height + 18);
                String end = INPUT.format(statistics.to().atZone(ZoneId.systemDefault()));
                g.drawString(end, Math.max(left + 200, left + width - g.getFontMetrics().stringWidth(end)), top + height + 18);
            }
            g.dispose();
        }
    }
}

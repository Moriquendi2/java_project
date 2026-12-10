/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.*;
import java.time.format.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.UserCategory;
import mia.parking.core.port.Clock;

/** Shared presentation and background operations for the two business pages.
 * 中文：为两个业务页面提供一致的布局及后台操作，不包含业务规则。
 */
abstract class BusinessPanel extends JPanel {
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    final ParkingControlService service;
    final Clock clock;
    final UiLanguage language;
    final JLabel feedback = new JLabel(" ");
    private final List<JButton> actions = new ArrayList<>();
    private SwingWorker<?, ?> worker;
    boolean busy;
    boolean disposed;

    /** Creates an operation page using existing theme tokens. 中文：按现有主题创建业务页面。 */
    BusinessPanel(ParkingControlService service, Clock clock, UiLanguage language, String title, String note) {
        this.service = service; this.clock = clock; this.language = language;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS)); setBackground(UiTheme.BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(22, 24, 24, 24));
        JLabel heading = new JLabel(title); heading.setFont(new Font(UiTheme.FONT_FAMILY, Font.BOLD, 24)); heading.setForeground(UiTheme.INK);
        heading.setAlignmentX(LEFT_ALIGNMENT); add(heading); add(Box.createVerticalStrut(8));
        JLabel source = new JLabel(note); source.setForeground(new Color(78, 98, 122)); source.setAlignmentX(LEFT_ALIGNMENT); add(source);
        add(Box.createVerticalStrut(14)); feedback.setForeground(UiTheme.BLUE); feedback.setAlignmentX(LEFT_ALIGNMENT); add(feedback);
    }
    /** Selects local copy. 中文：选择当前语言文案。 */
    final String t(String zh, String en) { return language == UiLanguage.CHINESE ? zh : en; }
    /** Translates business categories. 中文：翻译业务类别。 */
    final String category(UserCategory value) { return UiText.text(language, "vehicle.category." + value.name().toLowerCase(java.util.Locale.ROOT)); }
    /** Formats a timestamp for the local operator. 中文：按操作员本机时区显示时间。 */
    final String date(Instant at) { return at == null ? "—" : DATE.format(at.atZone(ZoneId.systemDefault())); }
    /** Parses a local operator timestamp. 中文：把本地时间输入转换为统一时间。 */
    final Instant parse(String input) { return LocalDateTime.parse(input.trim(), DATE).atZone(ZoneId.systemDefault()).toInstant(); }
    /** Adds a section heading. 中文：加入分区标题。 */
    final void section(String title) {
        add(Box.createVerticalStrut(18)); JLabel label = new JLabel(title); label.setFont(new Font(UiTheme.FONT_FAMILY, Font.BOLD, 16));
        label.setForeground(UiTheme.INK); label.setAlignmentX(LEFT_ALIGNMENT); add(label); add(Box.createVerticalStrut(8));
    }
    /** Builds a wrapping toolbar. 中文：创建可换行的操作栏。 */
    final JPanel row() { JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6)); panel.setOpaque(false); panel.setAlignmentX(LEFT_ALIGNMENT); panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90)); add(panel); return panel; }
    /** Adds a labeled accessible input. 中文：加入有标签和辅助名称的输入框。 */
    final void field(JPanel row, String title, JComponent input, String name) {
        JLabel label = new JLabel(title); label.setLabelFor(input); input.setName(name); input.getAccessibleContext().setAccessibleName(title); row.add(label); row.add(input);
    }
    /** Adds a consistent action button. 中文：加入一致的操作按钮。 */
    final JButton action(JPanel row, String caption, String name, Runnable callback) {
        JButton button = new UiButton(caption); button.setName(name); actions.add(button);
        button.addActionListener(event -> { if (!busy) { try { callback.run(); } catch (RuntimeException failure) { failed(failure); } } }); row.add(button); return button;
    }
    /** Creates a read-only sortable table. 中文：创建只读、可排序的表格。 */
    final JTable table(String name, int height, String... columns) {
        var model = new DefaultTableModel(columns, 0) {
            /** Rows are edited through explicit actions. 中文：只通过明确操作修改数据。 */
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model); table.setName(name); table.setRowHeight(30); table.setFillsViewportHeight(true);
        table.setFont(new Font(UiTheme.FONT_FAMILY, Font.PLAIN, 12)); table.setForeground(UiTheme.INK);
        table.setGridColor(UiTheme.LINE); table.setShowVerticalLines(false); table.setSelectionBackground(UiTheme.BLUE_SOFT); table.setSelectionForeground(UiTheme.INK);
        table.getTableHeader().setFont(new Font(UiTheme.FONT_FAMILY, Font.BOLD, 12)); table.getTableHeader().setBackground(UiTheme.PAPER); table.getTableHeader().setForeground(UiTheme.INK);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); table.setAutoCreateRowSorter(true);
        JScrollPane scroll = new JScrollPane(table); scroll.setColumnHeaderView(table.getTableHeader()); scroll.setAlignmentX(LEFT_ALIGNMENT); scroll.setPreferredSize(new Dimension(900, height));
        scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, height)); add(scroll); return table;
    }
    /** Publishes a complete table model in one event, preserving sort keys.
     * 中文：一次发布完整表格，保留排序条件，避免逐行更新造成排序器状态不同步。
     */
    final void replaceRows(JTable table, List<Object[]> rows) {
        var keys = table.getRowSorter().getSortKeys();
        var model = (DefaultTableModel) table.getModel();
        Object[] columns = new Object[model.getColumnCount()];
        for (int i = 0; i < columns.length; i++) columns[i] = model.getColumnName(i);
        model.setDataVector(rows.toArray(Object[][]::new), columns);
        table.getRowSorter().setSortKeys(keys);
    }
    /** Runs one operation off the Swing event thread. 中文：在 Swing 线程外串行执行查询或写入。 */
    final <T> void execute(Callable<T> task, Consumer<T> success) {
        if (disposed || busy) return;
        busy = true; actions.forEach(button -> button.setEnabled(false)); feedback.setForeground(UiTheme.BLUE); feedback.setText(t("处理中…", "Working…"));
        worker = new SwingWorker<T, Void>() {
            /** Performs data access away from the EDT. 中文：后台读写业务数据。 */
            @Override protected T doInBackground() throws Exception { return task.call(); }
            /** Publishes results only to a live page. 中文：只向仍有效的页面发布结果。 */
            @Override protected void done() {
                if (disposed) return;
                busy = false; actions.forEach(button -> button.setEnabled(true));
                try { T result = get(); feedback.setText(" "); success.accept(result); }
                catch (Exception failure) { failed(failure.getCause() == null ? failure : failure.getCause()); }
            }
        };
        worker.execute();
    }
    /** Shows useful input or connection feedback. 中文：显示输入或连接失败反馈。 */
    final void failed(Throwable failure) {
        feedback.setForeground(UiTheme.RED);
        String detail = failure.getMessage() == null ? "" : failure.getMessage();
        if (detail.contains("already exists")) detail = t("会员编号已存在。", "Membership ID already exists.");
        else if (detail.contains("not found")) detail = t("记录不存在，请刷新。", "Record not found; refresh the page.");
        else if (failure instanceof DateTimeException || failure instanceof IllegalArgumentException)
            detail = t("请检查编号、类别和有效期，时间格式为 yyyy-MM-dd HH:mm。", "Check the ID, category and dates (yyyy-MM-dd HH:mm).");
        else detail = t("请检查数据库连接与升级脚本，或刷新后重试。", "Check the database connection and upgrade script, or refresh and retry.");
        feedback.setText(t("操作未完成：", "Operation failed: ") + detail);
    }
    /** Stops publishing stale queries when the shell rebuilds. 中文：外壳重建后不再发布旧查询。 */
    final void disposePage() { disposed = true; if (worker != null) worker.cancel(false); }
    /** Refreshes data while retaining editing state. 中文：刷新数据并保留编辑状态。 */
    abstract void refreshData();
}

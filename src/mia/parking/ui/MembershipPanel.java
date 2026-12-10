/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.Clock;

/** Membership administration backed by the shared service.
 * 中文：通过共享业务服务管理会员及查看月费，不直接读写数据库。
 */
final class MembershipPanel extends BusinessPanel {
    private final JTextField search = new JTextField(16), id = new JTextField(14), from = new JTextField(16), until = new JTextField(16);
    private final JComboBox<String> status = new JComboBox<>();
    private final JComboBox<UserCategory> categoryFilter = new JComboBox<>(new UserCategory[]{null, UserCategory.SUBSCRIBER, UserCategory.AIRPORT_EMPLOYEE, UserCategory.AIRLINE_STAFF, UserCategory.PROFESSIONAL_TRANSPORT});
    private final JComboBox<UserCategory> category = new JComboBox<>(new UserCategory[]{UserCategory.SUBSCRIBER, UserCategory.AIRPORT_EMPLOYEE, UserCategory.AIRLINE_STAFF, UserCategory.PROFESSIONAL_TRANSPORT});
    private final JCheckBox enabled = new JCheckBox();
    private final JTable members, charges;
    private List<Membership> all = List.of(), visible = List.of();
    private List<MembershipCharge> payments = List.of();
    private String editingId, selectedId;
    private boolean updating;

    /** Keeps filters and unsaved edits through language changes. 中文：语言切换保留筛选及未保存编辑。 */
    record State(String search, int status, int categoryFilter, String selected, String editing, String id, UserCategory category, String from, String until, boolean enabled) { }
    /** Builds a list, inline editor and monthly ledger. 中文：构建会员列表、行内编辑器和月费记录。 */
    MembershipPanel(ParkingControlService service, Clock clock, UiLanguage language, State previous) {
        super(service, clock, language, language == UiLanguage.CHINESE ? "用户与订阅" : "Users & Subscriptions",
                service.isPersistent() ? (language == UiLanguage.CHINESE ? "MySQL 会员资料 · 修改只影响后续入场，已入场车辆保留原权益。" : "MySQL memberships · Changes apply to future entries; admitted visits keep their rights.")
                        : (language == UiLanguage.CHINESE ? "离线模式 · 会员修改仅本次运行有效，重启恢复 XML 资料。" : "Offline · Membership edits last for this run; restart restores XML data."));
        JPanel filters = row(); field(filters, t("搜索编号", "Find ID"), search, "membership.search");
        for (String value : new String[]{t("全部状态", "All states"), t("有效", "Active"), t("停用", "Disabled"), t("待生效", "Not started"), t("已到期", "Expired")}) status.addItem(value);
        field(filters, t("状态", "State"), status, "membership.filter");
        categoryFilter.setRenderer((list, value, index, selected, focus) -> new DefaultListCellRenderer().getListCellRendererComponent(list, value == null ? t("全部类别", "All categories") : category(value), index, selected, focus));
        field(filters, t("类别", "Category"), categoryFilter, "membership.category.filter");
        action(filters, t("筛选", "Filter"), "membership.filter.apply", this::showRows);
        action(filters, t("刷新", "Refresh"), "membership.refresh", this::refreshData);
        members = table("membership.table", 220, t("会员编号", "Membership"), t("用户类别", "Category"), t("有效开始", "Valid from"), t("有效结束", "Valid until"), t("状态", "State"));
        members.getSelectionModel().addListSelectionListener(event -> { if (!updating && !event.getValueIsAdjusting()) selected(); });
        section(t("会员资料", "Membership details"));
        JPanel editor = row(); field(editor, t("编号", "ID"), id, "membership.id");
        category.setRenderer((list, value, index, selected, focus) -> new DefaultListCellRenderer().getListCellRendererComponent(list, value == null ? "" : category(value), index, selected, focus));
        field(editor, t("类别", "Category"), category, "membership.category"); enabled.setText(t("启用", "Enabled")); enabled.setOpaque(false); enabled.setName("membership.enabled"); editor.add(enabled);
        JPanel dates = row(); field(dates, t("开始", "From"), from, "membership.from"); field(dates, t("结束（可空）", "Until (optional)"), until, "membership.until");
        JPanel buttons = row(); action(buttons, t("新建", "New"), "membership.new", this::newMember);
        action(buttons, t("保存会员", "Save membership"), "membership.save", this::save);
        action(buttons, t("停用 / 启用所选会员", "Disable / enable selected"), "membership.toggle", this::toggle);
        JLabel help = new JLabel(t("临时用户无需会员；月费沿用机场配置；时间使用本机时区。", "Occasional users need no membership. Monthly fees use airport configuration. Dates use local time."));
        help.setAlignmentX(LEFT_ALIGNMENT); help.setForeground(new Color(78, 98, 122)); add(help);
        section(t("专业运输月费记录", "Transport monthly payments"));
        charges = table("membership.charges", 170, t("会员编号", "Membership"), t("月份（UTC）", "Month (UTC)"), t("金额", "Amount"), t("结果", "Result"), t("记录时间", "Recorded"));
        newMember();
        if (previous != null) {
            search.setText(previous.search()); status.setSelectedIndex(previous.status()); categoryFilter.setSelectedIndex(previous.categoryFilter()); selectedId = previous.selected(); editingId = previous.editing();
            id.setText(previous.id()); id.setEditable(editingId == null); category.setSelectedItem(previous.category()); from.setText(previous.from()); until.setText(previous.until()); enabled.setSelected(previous.enabled());
        }
        refreshData();
    }
    /** Captures editor state. 中文：保存表单草稿。 */
    State state() { return new State(search.getText(), status.getSelectedIndex(), categoryFilter.getSelectedIndex(), selectedId, editingId, id.getText(), (UserCategory) category.getSelectedItem(), from.getText(), until.getText(), enabled.isSelected()); }
    /** Reads reference data and the ledger on a worker. 中文：后台读取会员及月费。 */
    @Override void refreshData() {
        execute(() -> new Data(service.getMemberships(), service.getMembershipCharges(null), service.getTransportMonthlyFee()), data -> {
            all = data.members(); payments = data.charges(); showRows();
            feedback.setForeground(UiTheme.BLUE); feedback.setText(t("会员 ", "Memberships: ") + all.size() + t(" · 专业运输月费 ", " · Transport monthly fee: ") + data.monthly().toPlainString());
        });
    }
    /** Bundles one consistent refresh. 中文：封装一次刷新结果。 */
    private record Data(List<Membership> members, List<MembershipCharge> charges, java.math.BigDecimal monthly) { }
    /** Filters rows without touching unsaved edits. 中文：筛选列表但不覆盖编辑草稿。 */
    private void showRows() {
        String term = search.getText().trim().toLowerCase(java.util.Locale.ROOT);
        visible = all.stream().filter(m -> m.id().toLowerCase(java.util.Locale.ROOT).contains(term))
                .filter(m -> categoryFilter.getSelectedItem() == null || m.category() == categoryFilter.getSelectedItem())
                .filter(m -> status.getSelectedIndex() == 0 || statusCode(m) == status.getSelectedIndex()).toList();
        updating = true;
        try {
            var rows = new java.util.ArrayList<Object[]>();
            for (var member : visible) rows.add(new Object[]{member.id(), category(member.category()), date(member.validFrom()), date(member.validUntil()), status.getItemAt(statusCode(member))});
            replaceRows(members, rows);
            for (int i = 0; i < visible.size(); i++) if (visible.get(i).id().equals(selectedId)) { int row = members.convertRowIndexToView(i); members.setRowSelectionInterval(row, row); }
        } finally { updating = false; }
        showCharges();
    }
    /** Determines enabled and date-based status. 中文：按启停与日期判断状态。 */
    private int statusCode(Membership member) { return !member.enabled() ? 2 : clock.now().isBefore(member.validFrom()) ? 3 : member.activeAt(clock.now()) ? 1 : 4; }
    /** Loads an explicitly selected record into the editor. 中文：明确选中记录时加载编辑器。 */
    private void selected() {
        int row = members.getSelectedRow(); if (row < 0) return;
        var member = visible.get(members.convertRowIndexToModel(row)); selectedId = member.id(); editingId = member.id();
        id.setText(member.id()); id.setEditable(false); category.setSelectedItem(member.category()); from.setText(date(member.validFrom()));
        until.setText(member.validUntil() == null ? "" : date(member.validUntil())); enabled.setSelected(member.enabled()); showCharges();
    }
    /** Clears the editor for a new immutable ID. 中文：清空表单以创建新编号。 */
    private void newMember() { editingId = null; selectedId = null; members.clearSelection(); id.setEditable(true); id.setText(""); category.setSelectedItem(UserCategory.SUBSCRIBER); from.setText(date(clock.now())); until.setText(""); enabled.setSelected(true); showCharges(); }
    /** Validates and commits one explicit save. 中文：校验并提交一次明确保存。 */
    private void save() {
        var member = new Membership(id.getText(), (UserCategory) category.getSelectedItem(), parse(from.getText()), until.getText().isBlank() ? null : parse(until.getText()), enabled.isSelected());
        boolean creating = editingId == null;
        if (!creating && !editingId.equals(member.id())) throw new IllegalArgumentException("Membership ID cannot change.");
        execute(() -> { if (creating) service.createMembership(member); else service.updateMembership(member); return member; }, saved -> {
            editingId = saved.id(); selectedId = saved.id(); id.setEditable(false); refreshData();
        });
    }
    /** Toggles the saved record, keeping its history. 中文：切换已保存记录的启停，保留历史。 */
    private void toggle() {
        var member = all.stream().filter(m -> m.id().equals(selectedId)).findFirst().orElseThrow(() -> new IllegalArgumentException("Select a membership."));
        var changed = new Membership(member.id(), member.category(), member.validFrom(), member.validUntil(), !member.enabled());
        execute(() -> { service.updateMembership(changed); return changed; }, saved -> { if (saved.id().equals(editingId)) enabled.setSelected(saved.enabled()); refreshData(); });
    }
    /** Shows selected membership payments, or all when nothing is selected. 中文：显示所选会员月费，未选中时显示全部。 */
    private void showCharges() {
        var rows = new java.util.ArrayList<Object[]>();
        payments.stream().filter(c -> selectedId == null || c.membershipId().equals(selectedId)).forEach(c -> rows.add(new Object[]{c.membershipId(), c.periodStart(), c.amount(), c.status().equals("PAID") ? t("已支付（模拟）", "Paid (simulated)") : t("失败", "Failed"), date(c.recordedAt())}));
        replaceRows(charges, rows);
    }
}

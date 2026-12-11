/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.Clock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Read-only quotes and explicit settlement through the existing exit flow.
 * 中文：只读预览费用，通过已有出场流程明确执行结算。
 */
final class SettlementPanel extends BusinessPanel {
    private final SimulatedDeviceGateway devices;
    private final ScenarioSimulator simulator;
    private final JTable sessions, history, monthly, items;
    private final JButton retry;
    private List<EmployeeMonthlyBill> bills = List.of();
    private String selectedBill;
    private final JLabel quote = new JLabel(" ");
    private final JComboBox<String> gate = new JComboBox<>(), method = new JComboBox<>(new String[]{"CARD", "MOBILE", "SUBSCRIPTION", "AUTO"});
    private final JTextField plate = new JTextField(12), from = new JTextField(16), to = new JTextField(16);
    private final JComboBox<String> outcome = new JComboBox<>();
    private final JButton settle;
    private List<Visit> visits = List.of();
    private List<SettlementRecord> records = List.of();
    private String selectedId;
    private String preferredGate;
    private boolean updating;

    /** Preserves date filters and selected payment controls. 中文：保存筛选及支付控件草稿。 */
    record State(String plate, String from, String to, int outcome, String selected, String gate, String method, String bill) {
        /** Supports previous drafts. 中文：兼容原有页面草稿。 */
        State(String plate,String from,String to,int outcome,String selected,String gate,String method) { this(plate,from,to,outcome,selected,gate,method,null); }
    }
    /** Pairs a visit with its pure price. 中文：关联停车会话及其只读报价。 */
    private record Visit(ParkingSession session, BillingQuote quote) { }
    /** Bundles one background refresh. 中文：封装后台刷新结果。 */
    private record Data(List<Visit> visits, List<SettlementRecord> records, List<EmployeeMonthlyBill> bills) { }
    /** Constructs current prices, exit actions and historical attempts. 中文：构建当前费用、出场操作及历史尝试。 */
    SettlementPanel(ParkingControlService service, SimulatedDeviceGateway devices, Clock clock, ScenarioSimulator simulator, UiLanguage language, State previous) {
        super(service, clock, language, language == UiLanguage.CHINESE ? "收费结算" : "Fees & Settlement",
                service.isPersistent() ? (language == UiLanguage.CHINESE ? "MySQL 结算历史 · 预览不扣费，支付通过设备模拟。" : "MySQL settlement history · Preview never charges; payment is simulated.")
                        : (language == UiLanguage.CHINESE ? "离线本次运行记录 · 预览不扣费，离位并到达出口后可结算。" : "Offline, current-run records · Preview never charges; settle after leaving the space and reaching the exit."));
        this.devices = devices; this.simulator = simulator;
        section(t("活动车辆费用", "Active visit prices"));
        sessions = table("fees.sessions", 220, t("车牌", "Plate"), t("用户类别", "Category"), t("实际停车（分钟）", "Parked minutes"), t("停车费", "Parking fee"), t("罚款", "Fine"), t("总额", "Total"), t("计价状态", "Price state"));
        sessions.getSelectionModel().addListSelectionListener(event -> { if (!updating && !event.getValueIsAdjusting()) updateSelection(); });
        quote.setName("fees.quote"); quote.setAlignmentX(LEFT_ALIGNMENT); quote.setForeground(UiTheme.INK); add(Box.createVerticalStrut(8)); add(quote);
        JPanel actions = row(); field(actions, t("出口", "Exit"), gate, "fees.gate"); field(actions, t("支付方式", "Payment"), method, "fees.method");
        method.setRenderer((list, value, index, selected, focus) -> new DefaultListCellRenderer().getListCellRendererComponent(list,
                value == null ? "" : paymentName(value), index, selected, focus));
        settle = action(actions, t("结算并出场", "Settle & exit"), "fees.settle", this::pay);
        action(actions, t("刷新费用与记录", "Refresh prices & history"), "fees.refresh", this::refreshData);
        section(t("结算记录", "Settlement history"));
        JPanel filters = row(); field(filters, t("车牌", "Plate"), plate, "fees.plate");
        outcome.addItem(t("全部结果", "All results")); outcome.addItem(t("成功", "Succeeded")); outcome.addItem(t("失败", "Failed")); outcome.addItem(t("待月结", "Deferred"));
        field(filters, t("结果", "Result"), outcome, "fees.outcome"); action(filters, t("筛选", "Filter"), "fees.filter", this::showHistory);
        JPanel dates = row(); field(dates, t("开始", "From"), from, "fees.from"); field(dates, t("结束（可空）", "Until (optional)"), to, "fees.to");
        action(dates, t("查询", "Query"), "fees.query", this::refreshData);
        history = table("fees.history", 250, t("时间", "Recorded"), t("车牌", "Plate"), t("类别", "Category"), t("方式", "Method"), t("停车费", "Parking fee"), t("罚款", "Fine"), t("总额", "Total"), t("结果", "Result"));
        section(t("员工月结 · 按出场月份（UTC）汇总", "Employee monthly bills · Exit month (UTC)"));
        monthly = table("fees.monthly", 180, t("会员", "Member"), t("月份", "Month"), t("停车费", "Parking fee"), t("罚款", "Fine"), t("总额", "Total"), t("状态", "Status"), t("扣款时间", "Attempted"), t("付款时间", "Paid at"), t("失败原因", "Failure"));
        JPanel billActions = row();
        retry = action(billActions,t("重试失败扣款", "Retry failed debit"),"fees.monthly.retry",this::retryBill);
        items = table("fees.monthly.items", 150,t("会话", "Visit"),t("车牌", "Plate"),t("出场时间", "Exited"),t("停车费", "Parking fee"),t("罚款", "Fine"));
        monthly.getSelectionModel().addListSelectionListener(event -> { if (!updating && !event.getValueIsAdjusting()) showBillItems(); });
        selectedBill = previous == null ? null : previous.bill();
        from.setText(previous == null ? date(clock.now().minus(Duration.ofDays(1))) : previous.from());
        if (previous != null) { plate.setText(previous.plate()); to.setText(previous.to()); outcome.setSelectedIndex(previous.outcome()); selectedId = previous.selected(); preferredGate = previous.gate(); method.setSelectedItem(previous.method()); }
        refreshData();
        if (previous != null && previous.gate() != null) gate.setSelectedItem(previous.gate());
    }
    /** Captures current controls. 中文：读取当前控件草稿。 */
    State state() { return new State(plate.getText(), from.getText(), to.getText(), outcome.getSelectedIndex(), selectedId, (String) gate.getSelectedItem(), (String) method.getSelectedItem(),selectedBill); }
    /** Refreshes quotes and history away from the EDT. 中文：后台刷新报价及历史。 */
    @Override void refreshData() {
        final Instant start, end;
        try { start = parse(from.getText()); end = to.getText().isBlank() ? clock.now().plusNanos(1) : parse(to.getText()); }
        catch (RuntimeException failure) { failed(failure); return; }
        execute(() -> {
            var result = new ArrayList<Visit>();
            for (var session : service.getActiveSessions()) {
                try { result.add(new Visit(session, service.getBillingQuote(session.id()))); }
                catch (IllegalArgumentException gone) { /* Visit may have completed between calls. 中文：会话可能已在两次查询间结束。 */ }
            }
            return new Data(List.copyOf(result), service.getSettlements(start, end),service.getEmployeeMonthlyBills());
        }, data -> { visits = data.visits(); records = data.records(); bills=data.bills(); showVisits(); showHistory(); showBills(); });
    }
    /** Updates only the data table, retaining selection and payment method. 中文：只刷新表格并保留选择及支付方式。 */
    private void showVisits() {
        updating = true;
        try {
            var rows = new ArrayList<Object[]>();
            for (var visit : visits) rows.add(new Object[]{visit.session().entry().plate(), category(visit.session().entry().userCategory()),
                    String.format(java.util.Locale.ROOT, "%.1f", visit.quote().duration().toSeconds() / 60.0), visit.quote().parkingFee(), visit.quote().fine(), visit.quote().total(),
                    visit.quote().estimated() ? t("当前估算", "Estimate") : t("离位定价", "Departed")});
            replaceRows(sessions, rows);
            int selected = -1;
            for (int i = 0; i < visits.size(); i++) if (visits.get(i).session().id().equals(selectedId)) selected = i;
            if (selected < 0 && !visits.isEmpty()) selected = 0;
            if (selected >= 0) { int row = sessions.convertRowIndexToView(selected); sessions.setRowSelectionInterval(row, row); }
        } finally { updating = false; }
        updateSelection();
    }
    /** Returns the selected row in model order. 中文：按模型顺序读取选择行。 */
    private Visit selected() { int row = sessions.getSelectedRow(); return row < 0 ? null : visits.get(sessions.convertRowIndexToModel(row)); }
    /** Updates valid exits and the non-charging quote label. 中文：更新合法出口和只读报价说明。 */
    private void updateSelection() {
        Visit selected = selected(); String oldGate = gate.getSelectedItem() == null ? preferredGate : (String) gate.getSelectedItem(); gate.removeAllItems();
        if (selected == null) { selectedId = null; quote.setText(t("暂无活动车辆，可在车辆出入场页登记。", "No active visits. Register a vehicle on Vehicle Flow.")); settle.setEnabled(false); return; }
        selectedId = selected.session().id();
        for (var exit : service.getAirportLayout().gatesFor(selected.session().actualSpaceId() == null ? selected.session().assignedSpaceId() : selected.session().actualSpaceId(), false)) gate.addItem(exit.id());
        if (oldGate != null) for (int i = 0; i < gate.getItemCount(); i++) if (oldGate.equals(gate.getItemAt(i))) gate.setSelectedIndex(i);
        preferredGate = (String) gate.getSelectedItem();
        boolean eligible = selected.session().leftSpaceAt() != null;
        var trip = simulator.activeTrips().stream().filter(v -> v.sessionId().equals(selectedId)).findFirst();
        if (trip.isPresent()) eligible &= trip.get().stage() == ScenarioSimulator.TripStage.PAYMENT;
        settle.setEnabled(!busy && eligible && gate.getItemCount() > 0);
        quote.setText(selected.session().entry().plate() + t(" · 停车费 ", " · Parking ") + selected.quote().parkingFee() + t(" + 罚款 ", " + fine ") + selected.quote().fine()
                + t(" = 总额 ", " = total ") + selected.quote().total() + (eligible ? t(" · 可结算（模拟）", " · Ready to settle (simulated)") : t(" · 请在车辆出入场页推进至出口", " · Advance to the exit on Vehicle Flow")));
    }
    /** Executes one payment through the same core as the vehicle page. 中文：通过车辆页面使用的同一核心执行一次支付。 */
    private void pay() {
        Visit visit = selected(); if (visit == null || !settle.isEnabled()) return;
        String exit = (String) gate.getSelectedItem(), payment = (String) method.getSelectedItem();
        execute(() -> {
            boolean simulated = simulator.activeTrips().stream().anyMatch(trip -> trip.sessionId().equals(visit.session().id()));
            if (simulated) return simulator.payAndExit(visit.session().id(), exit, payment);
            ExitRequest request = devices.captureExit(new ExitRequest(visit.session().entry().plate(), exit, payment));
            if (request == null) return new SettlementResult(visit.session().id(), visit.quote().parkingFee(), visit.quote().fine(), visit.quote().total(), false, false);
            return service.handleExit(request);
        }, result -> {
            String message = result.gateAllowed() ? (result.paid()?t("结算成功，出口已放行。总额：", "Settlement succeeded; exit authorized. Total: "):t("已放行、待月结。总额：", "Exit authorized; monthly debit pending. Total: ")) + result.total()
                    : t("支付未成功，车辆仍保留，可检查设备后重试。", "Payment failed; the visit is retained. Check devices and retry.");
            refreshData(); feedback.setText(message);
        });
    }
    /** Applies local plate and outcome filters. 中文：按车牌和结果筛选记录。 */
    private void showHistory() {
        var rows = new ArrayList<Object[]>();
        String term = plate.getText().trim().toUpperCase(java.util.Locale.ROOT);
        for (var record : records) {
            boolean paid = record.result().paid() && record.result().gateAllowed();
            boolean deferred = record.result().gateAllowed() && !record.result().paid();
            if (!record.plate().toUpperCase(java.util.Locale.ROOT).contains(term) || outcome.getSelectedIndex() == 1 && !paid || outcome.getSelectedIndex() == 2 && (paid||deferred) || outcome.getSelectedIndex()==3&&!deferred) continue;
            rows.add(new Object[]{date(record.recordedAt()), record.plate(), category(record.category()), paymentName(record.method()), record.result().parkingFee(), record.result().fine(), record.result().total(), paid ? t("成功", "Succeeded") : deferred?t("已放行、待月结", "Released, debit pending"):t("失败", "Failed")});
        }
        replaceRows(history, rows);
    }
    /** Renders frozen monthly totals and keeps selection. 中文：显示冻结月结金额并保留选择。 */
    private void showBills() {
        updating=true;
        try {
            var rows=new ArrayList<Object[]>();
            for(var bill:bills)rows.add(new Object[]{bill.membershipId(),bill.month(),bill.parkingFee(),bill.fine(),bill.total(),
                    switch(bill.status()){case OPEN->t("待月结", "Pending");case PAID->t("已付款", "Paid");case FAILED->t("扣款失败", "Debit failed");},
                    bill.attemptedAt()==null?"—":date(bill.attemptedAt()),bill.paidAt()==null?"—":date(bill.paidAt()),
                    bill.failure()==null?"—":t("模拟扣款被拒绝", "Simulated debit declined")});
            replaceRows(monthly,rows);
            int selected=0;for(int i=0;i<bills.size();i++)if(bills.get(i).id().equals(selectedBill))selected=i;
            if(!bills.isEmpty()){int view=monthly.convertRowIndexToView(selected);monthly.setRowSelectionInterval(view,view);}
        } finally { updating=false; }
        showBillItems();
    }
    /** Displays the selected bill's immutable visit charges. 中文：展示所选账单冻结的会话费用。 */
    private void showBillItems() {
        var rows=new ArrayList<Object[]>();int row=monthly.getSelectedRow();retry.setEnabled(false);
        if(row>=0){var bill=bills.get(monthly.convertRowIndexToModel(row));selectedBill=bill.id();
            for(var item:bill.items())rows.add(new Object[]{item.sessionId(),item.plate(),date(item.exitedAt()),item.parkingFee(),item.fine()});
            retry.setEnabled(!busy&&bill.status()==EmployeeMonthlyBill.Status.FAILED&&bill.month().isBefore(clock.now().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1)));
        }
        replaceRows(items,rows);
    }
    /** Explicitly retries a closed failed bill. 中文：人工重试已结束月份的失败账单。 */
    private void retryBill(){int row=monthly.getSelectedRow();if(row<0||!retry.isEnabled())return;var bill=bills.get(monthly.convertRowIndexToModel(row));
        execute(()->service.retryEmployeeMonthlyBill(bill.membershipId(),bill.month()),result->{refreshData();feedback.setText(result.status()==EmployeeMonthlyBill.Status.PAID?t("月结扣款成功", "Monthly debit succeeded"):t("扣款失败，账单已保留", "Debit failed; bill retained"));});
    }
    /** Translates settlement routes without altering business values. 中文：翻译支付方式，不改变业务值。 */
    private String paymentName(String value) {
        return switch (value) { case "CARD" -> t("银行卡", "Card"); case "MOBILE" -> t("移动支付", "Mobile"); case "SUBSCRIPTION" -> t("订阅卡", "Subscription card");
            case "AUTO", "AUTO_DEBIT" -> t("自动扣款", "Automatic debit"); case "MONTHLY_DEBIT" -> t("员工月结", "Staff monthly debit"); case "MONTHLY_PASS" -> t("运输月包", "Transport pass"); default -> value; };
    }
}

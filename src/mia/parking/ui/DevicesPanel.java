/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.PatrolReport;
import mia.parking.core.port.Clock;
import mia.parking.core.port.DeviceSnapshot;
import mia.parking.simulation.device.SimulatedDeviceGateway;

/** Individual equipment ledger backed by native JTable virtualization.
 * 中文：使用原生 JTable 按需绘制的单设备台账。
 */
final class DevicesPanel extends JPanel {
    /** Session-only filter and selection state. 中文：本次运行内的筛选和选择状态。 */
    static final class State { String query="",kind="ALL",zone="ALL",health="ALL",selected; }
    private final ParkingControlService service;
    private final SimulatedDeviceGateway gateway;
    private final Clock clock;
    private final UiLanguage language;
    private final State state;
    private final java.util.function.Consumer<String> showSpace;
    private final DefaultTableModel model;
    private final JTable table;
    private final JLabel feedback=new JLabel(" "),details=new JLabel(" ");
    private final JLabel[] metricValues=new JLabel[4];
    private List<DeviceSnapshot> rows=List.of();
    private List<DeviceSnapshot> last=List.of();

    /** Creates filter controls, summary cards and one native table. 中文：创建筛选控件、摘要卡片和原生台账表。 */
    DevicesPanel(ParkingControlService service,SimulatedDeviceGateway gateway,Clock clock,UiLanguage language,
                 State state,java.util.function.Consumer<String> showSpace){
        super(new BorderLayout(0,16));this.service=service;this.gateway=gateway;this.clock=clock;this.language=language;this.state=state;this.showSpace=showSpace;
        setBackground(UiTheme.BACKGROUND);setBorder(BorderFactory.createEmptyBorder(22,26,24,26));
        JPanel top=new JPanel();top.setOpaque(false);top.setLayout(new BoxLayout(top,BoxLayout.Y_AXIS));
        JLabel title=new JLabel(text("nav.devices"));title.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,23));title.setForeground(UiTheme.INK);title.setAlignmentX(LEFT_ALIGNMENT);top.add(title);
        JLabel note=new JLabel(text("device.ledger.note"));note.setForeground(UiTheme.MUTED);note.setAlignmentX(LEFT_ALIGNMENT);top.add(Box.createVerticalStrut(7));top.add(note);top.add(Box.createVerticalStrut(17));
        JPanel metrics=new JPanel(new GridLayout(1,4,13,0));metrics.setOpaque(false);metrics.setAlignmentX(LEFT_ALIGNMENT);
        for(int index=0;index<4;index++){
            JPanel card=new JPanel(new BorderLayout(0,10));card.setBackground(Color.WHITE);card.setBorder(UiTheme.cardBorder(15,17,15,17));
            JLabel caption=new JLabel(text("device.metric."+index));caption.setForeground(UiTheme.MUTED);card.add(caption,BorderLayout.NORTH);
            metricValues[index]=new JLabel();metricValues[index].setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,25));metricValues[index].setForeground(index==3?UiTheme.RED:UiTheme.BLUE);
            card.add(metricValues[index],BorderLayout.CENTER);metrics.add(card);
        }
        top.add(metrics);add(top,BorderLayout.NORTH);
        JPanel ledger=new JPanel(new BorderLayout(0,10));ledger.setBackground(Color.WHITE);ledger.setBorder(UiTheme.cardBorder(14,16,14,16));
        JPanel filters=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));filters.setOpaque(false);
        JTextField search=new JTextField(state.query,18);search.setToolTipText(text("device.search"));
        JComboBox<String> kind=combo(java.util.stream.Stream.concat(java.util.stream.Stream.of("ALL"),java.util.Arrays.stream(DeviceSnapshot.Kind.values()).map(Enum::name)).toArray(String[]::new),state.kind,"device.kind.");
        JComboBox<String> zones=combo(java.util.stream.Stream.concat(java.util.stream.Stream.of("ALL"),service.getAirportLayout().zones().stream().map(z->z.id())).toArray(String[]::new),state.zone,"zone");
        JComboBox<String> health=combo(new String[]{"ALL","ONLINE","OFFLINE"},state.health,"device.health.");
        filters.add(search);filters.add(kind);filters.add(zones);filters.add(health);
        JButton all=new UiButton(text("device.testAll"));all.addActionListener(e->{long failures=gateway.queryDevices().stream().filter(d->!gateway.selfTest(d.id())).count();feedback.setText(text("device.test.summary").formatted(failures));refresh();});filters.add(all);
        ledger.add(filters,BorderLayout.NORTH);
        model=new DefaultTableModel(new Object[]{text("layout.id"),text("device.type"),text("detail.zone"),text("device.location"),text("device.network"),text("device.lastEvent"),text("device.eventTime")},0){
            /** Keeps the ledger read-only. 中文：台账不可直接编辑。 */
            @Override public boolean isCellEditable(int row,int column){return false;}
        };
        table=new JTable(model);table.setRowHeight(31);table.setAutoCreateRowSorter(true);table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,12));
        table.setGridColor(UiTheme.LINE);table.setSelectionBackground(UiTheme.BLUE_SOFT);
        table.getColumnModel().getColumn(0).setPreferredWidth(195);table.getColumnModel().getColumn(1).setPreferredWidth(135);
        table.getColumnModel().getColumn(5).setPreferredWidth(170);table.getColumnModel().getColumn(6).setPreferredWidth(150);
        JScrollPane scroll=new JScrollPane(table);scroll.setColumnHeaderView(table.getTableHeader());scroll.setPreferredSize(new Dimension(1000,430));ledger.add(scroll,BorderLayout.CENTER);
        JPanel bottom=new JPanel(new BorderLayout(0,7));bottom.setOpaque(false);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,7,0));actions.setOpaque(false);
        for(String action:List.of("selfTest","restart","fail","space")){
            JButton button=new UiButton(text("device.action."+action));button.addActionListener(e->act(action));actions.add(button);
        }
        bottom.add(details,BorderLayout.NORTH);bottom.add(actions,BorderLayout.CENTER);feedback.setForeground(UiTheme.BLUE);bottom.add(feedback,BorderLayout.SOUTH);ledger.add(bottom,BorderLayout.SOUTH);add(ledger,BorderLayout.CENTER);
        search.getDocument().addDocumentListener(new DocumentListener(){
            /** Applies a changed search string. 中文：应用变化的搜索条件。 */
            private void changed(){state.query=search.getText();filter();}
            /** Handles inserted text. 中文：处理新增文本。 */
            @Override public void insertUpdate(DocumentEvent e){changed();}
            /** Handles removed text. 中文：处理删除文本。 */
            @Override public void removeUpdate(DocumentEvent e){changed();}
            /** Handles replaced text. 中文：处理替换文本。 */
            @Override public void changedUpdate(DocumentEvent e){changed();}
        });
        kind.addActionListener(e->{state.kind=(String)kind.getSelectedItem();filter();});zones.addActionListener(e->{state.zone=(String)zones.getSelectedItem();filter();});health.addActionListener(e->{state.health=(String)health.getSelectedItem();filter();});
        table.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&table.getSelectedRow()>=0){state.selected=rows.get(table.convertRowIndexToModel(table.getSelectedRow())).id();showDetails();}});
        refresh();
    }
    /** Creates a localized filter while preserving business IDs. 中文：创建本地化筛选器，保留业务编号。 */
    private JComboBox<String> combo(String[] values,String selected,String prefix){
        JComboBox<String> combo=new JComboBox<>(values);combo.setSelectedItem(selected);
        combo.setRenderer((list,value,index,active,focus)->new DefaultListCellRenderer().getListCellRendererComponent(list,
                "ALL".equals(value)?text(prefix.equals("zone")?"device.zone.all":prefix+"all"):prefix.equals("zone")?value:text(prefix+value.toLowerCase(java.util.Locale.ROOT)),index,active,focus));return combo;
    }
    /** Refreshes equipment state without replacing controls. 中文：不替换控件，刷新设备状态。 */
    void refresh(){List<DeviceSnapshot> devices=gateway.queryDevices();if(devices.equals(last))return;last=devices;
        metricValues[0].setText(count(DeviceSnapshot.Kind.CAMERA));metricValues[1].setText(count(DeviceSnapshot.Kind.SENSOR));metricValues[2].setText(count(DeviceSnapshot.Kind.GATE));
        metricValues[3].setText(""+last.stream().filter(d->!d.online()).count());filter();}
    /** Counts online and total devices of one role. 中文：统计某类设备在线数和总数。 */
    private String count(DeviceSnapshot.Kind kind){return last.stream().filter(d->d.kind()==kind&&d.online()).count()+" / "+last.stream().filter(d->d.kind()==kind).count();}
    /** Filters data while keeping selection and native scrolling. 中文：筛选数据并保留选择及原生滚动。 */
    private void filter(){
        java.awt.Point position=table.getParent() instanceof JViewport viewport?viewport.getViewPosition():new java.awt.Point();
        String query=state.query.trim().toLowerCase(java.util.Locale.ROOT);
        rows=last.stream().filter(d->state.kind.equals("ALL")||d.kind().name().equals(state.kind))
                .filter(d->state.zone.equals("ALL")||state.zone.equals(d.zoneId()))
                .filter(d->state.health.equals("ALL")||d.online()==state.health.equals("ONLINE"))
                .filter(d->(d.id()+" "+d.zoneId()+" "+d.spaceId()+" "+d.gateId()).toLowerCase(java.util.Locale.ROOT).contains(query)).toList();
        String selected=state.selected;table.clearSelection();model.setRowCount(0);
        DateTimeFormatter format=DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
        for(DeviceSnapshot d:rows)model.addRow(new Object[]{d.id(),text("device.kind."+d.kind().name().toLowerCase(java.util.Locale.ROOT)),
                value(d.zoneId()),value(d.spaceId()==null?d.gateId():d.spaceId()),text(d.online()?"device.health.online":"device.health.offline"),text("device.event."+d.lastEvent().toLowerCase(java.util.Locale.ROOT)),format.format(d.lastEventAt())});
        for(int row=0;row<rows.size();row++)if(rows.get(row).id().equals(selected)){int view=table.convertRowIndexToView(row);table.getSelectionModel().setSelectionInterval(view,view);break;}
        state.selected=selected;if(table.getParent() instanceof JViewport viewport)viewport.setViewPosition(position);showDetails();
    }
    /** Selects a map-referenced individual device. 中文：选中地图指向的单设备。 */
    void select(String id){state.selected=id;state.query="";state.kind="ALL";state.zone="ALL";state.health="ALL";filter();}
    /** Shows selected equipment identity and associated space state. 中文：显示所选设备及关联车位状态。 */
    private void showDetails(){DeviceSnapshot device=last.stream().filter(d->d.id().equals(state.selected)).findFirst().orElse(null);
        details.setText(device==null?text("device.select"):device.id()+" · "+text("device.kind."+device.kind().name().toLowerCase(java.util.Locale.ROOT))+" · "+text(device.online()?"device.health.online":"device.health.offline"));}
    /** Executes self-test, restart, fault injection or associated-space control. 中文：执行自检、重启、故障注入或关联车位控制。 */
    private void act(String action){DeviceSnapshot device=last.stream().filter(d->d.id().equals(state.selected)).findFirst().orElse(null);if(device==null){feedback.setText(text("device.select"));return;}
        switch(action){
            case "selfTest"->feedback.setText(text(gateway.selfTest(device.id())?"device.test.pass":"device.test.fail"));
            case "restart"->{gateway.restartDevice(device.id());feedback.setText(text("device.test.pass"));}
            case "fail"->{var event=gateway.failDevice(device.spaceId(),device.id(),null);if(device.spaceId()!=null)service.handleSpaceEvent(event);
                else service.reportPatrolFinding(new PatrolReport(null,null,Incident.Type.DEVICE_FAILURE,device.id(),clock.now()));feedback.setText(text("device.failure.sent"));}
            case "space"->{if(device.spaceId()!=null)showSpace.accept(device.spaceId());else if(device.kind()==DeviceSnapshot.Kind.GATE)gateway.setGateOpen(device.gateId(),true);else feedback.setText(text("device.noSpace"));}
            default->{}
        }refresh();
    }
    /** Preserves absent business values as a dash. 中文：用横线显示缺省业务值。 */
    private String value(String value){return value==null?"—":value;}
    /** Reads localized page text. 中文：读取页面本地化文案。 */
    private String text(String key){return UiText.text(language,key);}
}

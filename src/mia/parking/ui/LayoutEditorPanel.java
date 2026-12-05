/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.AirportLayout.*;
import mia.parking.core.domain.ParkingSpaceCategory;

/** Detached multi-airport layout editor; applying is owned by the app composition root.
 * 中文：支持不同机场的独立布局草稿，应用操作由应用装配层负责。
 */
final class LayoutEditorPanel extends JPanel {
    private final AirportLayout original;
    private final UiLanguage language;
    private final DefaultTableModel terminals, zones, gates, counts, attributes;
    private final JTable terminalTable, zoneTable, gateTable, countTable, spaceTable;
    private final JLabel feedback = new JLabel(" ");
    private AirportLayout draft;

    /** Creates reference tables and a per-space distance editor. 中文：创建基础实体表及逐车位距离编辑表。 */
    LayoutEditorPanel(AirportLayout layout, UiLanguage language, Consumer<AirportLayout> apply) {
        super(new BorderLayout(10,12));
        this.original = layout; this.draft = layout; this.language = language;
        setBackground(UiTheme.SURFACE); setBorder(UiTheme.cardBorder(16,18,16,18));
        add(new JLabel(text("layout.note")), BorderLayout.NORTH);
        terminals = model(new Object[]{text("layout.id"),text("layout.name")});
        zones = model(new Object[]{text("layout.id"),text("layout.name"),text("layout.serves")});
        gates = model(new Object[]{text("layout.id"),text("layout.name"),text("layout.direction")});
        counts = model(new Object[]{text("detail.zone"),text("layout.aisle"),text("layout.count")});
        attributes = model(columns(layout.gates()));
        for (Terminal terminal : layout.terminals()) terminals.addRow(new Object[]{terminal.id(),terminal.name()});
        for (Zone zone : layout.zones()) zones.addRow(new Object[]{zone.id(),zone.name(),String.join(",",zone.terminalIds())});
        for (Gate gate : layout.gates()) gates.addRow(new Object[]{gate.id(),gate.name(),gate.type()});
        Map<List<String>,Integer> groups = new LinkedHashMap<>();
        for (Space space : layout.spaces()) groups.merge(List.of(space.zoneId(),space.aisleCode()),1,Integer::sum);
        groups.forEach((key,count) -> counts.addRow(new Object[]{key.get(0),key.get(1),count}));
        terminalTable=table(terminals);zoneTable=table(zones);gateTable=table(gates);countTable=table(counts);spaceTable=table(attributes);
        gateTable.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(new JComboBox<>(GateType.values())));
        gateTable.getColumnModel().getColumn(2).setCellRenderer((table,value,selected,focus,row,column) ->
                new javax.swing.table.DefaultTableCellRenderer().getTableCellRendererComponent(table,
                        text("gate.type."+value.toString().toLowerCase(java.util.Locale.ROOT)),selected,focus,row,column));
        populateSpaces(layout);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(text("layout.terminals"),editableTable(terminalTable,new Object[]{"", ""}));
        tabs.addTab(text("layout.zones"),editableTable(zoneTable,new Object[]{"", "", ""}));
        tabs.addTab(text("device.gates"),editableTable(gateTable,new Object[]{"", "", GateType.BOTH}));
        tabs.addTab(text("layout.structure"),editableTable(countTable,new Object[]{"", "", 1}));
        tabs.addTab(text("layout.attributes"),scroll(spaceTable));
        add(tabs,BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout());bottom.setOpaque(false);
        feedback.setForeground(UiTheme.RED);bottom.add(feedback,BorderLayout.NORTH);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.setOpaque(false);
        JButton preview=new UiButton(text("layout.preview"));
        preview.addActionListener(event -> {
            try { rebuildRows();tabs.setSelectedIndex(4);feedback.setText(text("layout.preview.ready")); }
            catch (IllegalArgumentException failure) { feedback.setText(text("layout.invalid")); }
        });
        JButton save=new UiButton(text("layout.apply"));
        save.addActionListener(event -> {
            try { rebuildRows();apply.accept(draft);feedback.setText(" "); }
            catch (IllegalArgumentException | IllegalStateException failure) {
                feedback.setText(text(failure instanceof IllegalStateException ? "layout.busy" : "layout.invalid"));
            }
        });
        actions.add(preview);actions.add(save);bottom.add(actions,BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);
        setPreferredSize(new Dimension(980,590));
    }

    /** Creates typed, directly editable tables without per-row Swing controls. 中文：创建直接编辑的数据表，不为每行创建组件。 */
    private DefaultTableModel model(Object[] columns) {
        return new DefaultTableModel(columns,0) {
            /** Uses safe types for booleans, counts and categories. 中文：为设施、数量和类别提供正确编辑类型。 */
            @Override public Class<?> getColumnClass(int column) {
                if (this==counts && column==2) return Integer.class;
                if (this==attributes) return column==4 ? ParkingSpaceCategory.class
                        : column>=5 && column<=7 ? Boolean.class : column>=8 ? Integer.class : String.class;
                return Object.class;
            }
            /** Keeps generated space identifiers and location stable. 中文：保持生成的车位编号及位置稳定。 */
            @Override public boolean isCellEditable(int row,int column) { return this!=attributes || column>=4; }
        };
    }

    /** Builds a native table with readable dimensions. 中文：创建尺寸可读的原生表格。 */
    private JTable table(DefaultTableModel model) {
        JTable table=new JTable(model);table.setRowHeight(29);table.setFillsViewportHeight(true);
        table.setFont(new java.awt.Font(UiTheme.FONT_FAMILY,java.awt.Font.PLAIN,12));
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int column=0;column<table.getColumnCount();column++) table.getColumnModel().getColumn(column).setPreferredWidth(column==1?180:125);
        return table;
    }

    /** Adds and removes reference rows in the detached draft. 中文：在独立草稿中添加或删除基础资料行。 */
    private JPanel editableTable(JTable table,Object[] empty) {
        JPanel panel=new JPanel(new BorderLayout());panel.add(scroll(table),BorderLayout.CENTER);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton add=new UiButton(text("layout.add"));add.addActionListener(event -> ((DefaultTableModel)table.getModel()).addRow(empty.clone()));
        JButton remove=new UiButton(text("layout.remove"));remove.addActionListener(event -> {
            commit(table);int[] rows=table.getSelectedRows();for (int i=rows.length-1;i>=0;i--)
                ((DefaultTableModel)table.getModel()).removeRow(table.convertRowIndexToModel(rows[i]));
        });
        actions.add(add);actions.add(remove);panel.add(actions,BorderLayout.SOUTH);return panel;
    }

    /** Keeps headers visible in native and offscreen views. 中文：为原生窗口及离屏预览安装表头。 */
    private JScrollPane scroll(JTable table) { JScrollPane scroll=new JScrollPane(table);scroll.setColumnHeaderView(table.getTableHeader());return scroll; }
    /** Commits cell edits before validating. 中文：校验前提交单元格编辑。 */
    private void commit(JTable table) { if(table.isEditing()&&!table.getCellEditor().stopCellEditing())throw new IllegalArgumentException(); }
    /** Reads a required cell. 中文：读取必填单元格。 */
    private String cell(DefaultTableModel model,int row,int column) {
        Object value=model.getValueAt(row,column);if(value==null||value.toString().isBlank())throw new IllegalArgumentException();
        return value.toString().trim();
    }

    /** Rebuilds arbitrary aisle groups while preserving stable space identities and edits.
     * 中文：重建任意车道分组，同时保留稳定车位编号及属性编辑。
     */
    private void rebuildRows() {
        for(JTable table:List.of(terminalTable,zoneTable,gateTable,countTable,spaceTable))commit(table);
        Map<String,Space> edited=new LinkedHashMap<>();
        Map<String,Map<String,Integer>> editedRoutes=new LinkedHashMap<>();
        for(int row=0;row<attributes.getRowCount();row++) {
            Space previous=draft.space(cell(attributes,row,0));
            Space space=new Space(previous.id(),previous.zoneId(),previous.aisleCode(),previous.number(),
                    (ParkingSpaceCategory)attributes.getValueAt(row,4),(Boolean)attributes.getValueAt(row,5),
                    (Boolean)attributes.getValueAt(row,6),(Boolean)attributes.getValueAt(row,7));
            edited.put(space.id(),space);
            Map<String,Integer> routes=new LinkedHashMap<>();
            for(int col=8;col<attributes.getColumnCount();col++) {
                int distance=Integer.parseInt(cell(attributes,row,col));if(distance<=0)throw new IllegalArgumentException();
                routes.put(draft.gates().get(col-8).id(),distance);
            }
            editedRoutes.put(space.id(),routes);
        }
        List<Terminal> nextTerminals=new ArrayList<>();
        for(int row=0;row<terminals.getRowCount();row++)nextTerminals.add(new Terminal(cell(terminals,row,0),cell(terminals,row,1)));
        List<Zone> nextZones=new ArrayList<>();
        for(int row=0;row<zones.getRowCount();row++) {
            String value=zones.getValueAt(row,2)==null?"":zones.getValueAt(row,2).toString();
            var served=java.util.Arrays.stream(value.split(",")).map(String::trim).filter(v->!v.isEmpty()).distinct().toList();
            nextZones.add(new Zone(cell(zones,row,0),cell(zones,row,1),served));
        }
        List<Gate> nextGates=new ArrayList<>();
        for(int row=0;row<gates.getRowCount();row++)nextGates.add(new Gate(cell(gates,row,0),cell(gates,row,1),GateType.valueOf(cell(gates,row,2))));
        List<Space> spaces=new ArrayList<>();
        java.util.Set<List<String>> seen=new java.util.HashSet<>();
        for(int row=0;row<counts.getRowCount();row++) {
            String zone=cell(counts,row,0),aisle=cell(counts,row,1);int count=Integer.parseInt(cell(counts,row,2));
            if(count<0||count>10000||!seen.add(List.of(zone,aisle)))throw new IllegalArgumentException();
            List<Space> old=edited.values().stream().filter(s->s.zoneId().equals(zone)&&s.aisleCode().equals(aisle)).toList();
            for(int index=0;index<count;index++) {
                if(index<old.size())spaces.add(old.get(index));
                else spaces.add(new Space(zone+"/"+aisle+"/"+(index+1),zone,aisle,""+(index+1),ParkingSpaceCategory.GENERAL,false,false,false));
            }
        }
        if(spaces.isEmpty())throw new IllegalArgumentException();
        Map<String,Map<String,Integer>> walking=new LinkedHashMap<>(),driving=new LinkedHashMap<>();
        for(Space space:spaces) {
            Map<String,Integer> walk=new LinkedHashMap<>(),drive=new LinkedHashMap<>();
            Zone zone=nextZones.stream().filter(z->z.id().equals(space.zoneId())).findFirst().orElseThrow(IllegalArgumentException::new);
            for(String destination:zone.terminalIds())walk.put(destination,draft.terminalDistances().getOrDefault(space.id(),Map.of()).getOrDefault(destination,200));
            for(Gate gate:nextGates)drive.put(gate.id(),editedRoutes.getOrDefault(space.id(),Map.of()).getOrDefault(gate.id(),300));
            walking.put(space.id(),walk);driving.put(space.id(),drive);
        }
        Map<String,MapNode> geometry=new LinkedHashMap<>();
        nextTerminals.forEach(t -> {var shape=original.geometry().get("terminal:"+t.id());if(shape!=null)geometry.put("terminal:"+t.id(),shape);});
        nextZones.forEach(z -> {var shape=original.geometry().get("zone:"+z.id());if(shape!=null)geometry.put("zone:"+z.id(),shape);});
        nextGates.forEach(g -> {var shape=original.geometry().get("gate:"+g.id());if(shape!=null)geometry.put("gate:"+g.id(),shape);});
        AirportLayout next=new AirportLayout(original.id(),original.name(),nextTerminals,nextZones,nextGates,spaces,walking,driving,geometry,
                nextGates.equals(original.gates())&&nextZones.equals(original.zones())?original.roads():List.of());
        draft=next;populateSpaces(next);
    }

    /** Defines space attributes and one distance column per actual gate. 中文：按实际闸口生成属性和距离列。 */
    private Object[] columns(List<Gate> gates) {
        List<Object> columns=new ArrayList<>(List.of(text("layout.id"),text("detail.zone"),text("layout.aisle"),text("layout.number"),
                text("detail.category"),text("layout.longstay"),text("detail.accessible"),text("detail.charging")));
        gates.forEach(g -> columns.add(g.id()+" (m)"));return columns.toArray();
    }
    /** Populates validated draft records without touching the live airport. 中文：填充已校验草稿，不接触运行机场。 */
    private void populateSpaces(AirportLayout layout) {
        attributes.setColumnIdentifiers(columns(layout.gates()));attributes.setRowCount(0);
        for(Space space:layout.spaces()) {
            List<Object> row=new ArrayList<>(List.of(space.id(),space.zoneId(),space.aisleCode(),space.number(),space.category(),
                    space.longStay(),space.accessible(),space.charging()));
            layout.gates().forEach(g -> row.add(layout.gateDistances().getOrDefault(space.id(),Map.of()).getOrDefault(g.id(),300)));
            attributes.addRow(row.toArray());
        }
        if(spaceTable!=null) {
            var categories=new JComboBox<>(ParkingSpaceCategory.values());
            categories.setRenderer((list,item,index,selected,focus)->new DefaultListCellRenderer().getListCellRendererComponent(list,
                    text("category."+item.name().toLowerCase(java.util.Locale.ROOT)),index,selected,focus));
            spaceTable.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(categories));
            spaceTable.getColumnModel().getColumn(4).setCellRenderer((table,value,selected,focus,row,col)->
                    new javax.swing.table.DefaultTableCellRenderer().getTableCellRendererComponent(table,
                            text("category."+value.toString().toLowerCase(java.util.Locale.ROOT)),selected,focus,row,col));
            for(int col=0;col<spaceTable.getColumnCount();col++)spaceTable.getColumnModel().getColumn(col).setPreferredWidth(col==0?160:125);
        }
    }
    /** Reads localized editor text. 中文：读取编辑器本地化文案。 */
    private String text(String key){return UiText.text(language,key);}
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.*;
import mia.parking.core.domain.*;

/** Compact overview cards with independent reading positions. 中文：紧凑总览卡片及独立阅读位置。 */
final class OverviewSummaryPanel extends JPanel {
    /** Session-only scroll anchors, shared across refreshes and languages. 中文：刷新及语言切换共用的会话内滚动锚点。 */
    static final class State { String event; int offset, eventY, zoneY; }
    private final State state;
    private final JScrollPane events, zones;
    private final Rows eventRows = new Rows(), zoneRows = new Rows();
    private final UiLanguage language;
    private boolean restore = true;

    /** Builds bounded equal-height cards using real snapshot data. 中文：根据真实快照构建等高且限高的卡片。 */
    OverviewSummaryPanel(AirportLayout airport, DashboardSnapshot snapshot, UiLanguage language, State state) {
        super(new GridLayout(1,2,16,0)); this.state=state; this.language=language;
        setName("overview.summary");setOpaque(false);setAlignmentX(LEFT_ALIGNMENT);
        for(var zone:snapshot.zones()) {
            String name=airport.zones().stream().filter(z->z.id().equals(zone.zoneId())).map(AirportLayout.Zone::name).findFirst().orElse(zone.zoneId());
            int percent=zone.occupancyPercent();Color color=percent>=90?UiTheme.RED:percent>=80?UiTheme.AMBER:percent>=50?UiTheme.BLUE:UiTheme.GREEN;
            long available=snapshot.spaces().stream().filter(s->s.zoneId().equals(zone.zoneId())&&s.enabled()&&s.status()==ParkingSpaceStatus.FREE).count();
            String detail=text("zone.capacity.detail").formatted(zone.totalSpaces(),available,text(percent>=90?"zone.capacity.critical":percent>=80?"zone.capacity.warning":"zone.capacity.normal"));
            JPanel row=new JPanel(new BorderLayout(0,4));row.setOpaque(false);row.setName("overview.zone.row");
            JPanel top=new JPanel(new BorderLayout(12,0));top.setOpaque(false);
            top.add(label(name,12,UiTheme.INK,true),BorderLayout.CENTER);top.add(label(percent+"%",12,UiTheme.INK,true),BorderLayout.EAST);
            JPanel copy=new JPanel(new BorderLayout(0,3));copy.setOpaque(false);copy.add(top,BorderLayout.NORTH);copy.add(label(detail,10,UiTheme.MUTED,false),BorderLayout.CENTER);
            row.add(copy,BorderLayout.CENTER);
            JProgressBar progress=new JProgressBar(0,100);progress.setValue(percent);progress.setBorderPainted(false);progress.setForeground(color);progress.setBackground(UiTheme.LINE);
            progress.setPreferredSize(new Dimension(100,8));progress.setMinimumSize(new Dimension(0,8));row.add(progress,BorderLayout.SOUTH);
            append(zoneRows,row);zoneRows.add(Box.createVerticalStrut(12));
        }
        if(snapshot.zones().isEmpty())append(zoneRows,label("—",12,UiTheme.MUTED,false));
        JPanel legend=new JPanel(new FlowLayout(FlowLayout.LEFT,12,0));legend.setOpaque(false);
        legend.add(label("● "+text("legend.free"),10,UiTheme.GREEN,false));
        legend.add(label("● "+text("legend.allocated"),10,UiTheme.GREEN,false));
        legend.add(label("● "+text("legend.warning"),10,UiTheme.AMBER,false));
        if(snapshot.recentIncidents().isEmpty())append(eventRows,event("--:--",text("demo.started"),text("demo.sample.data"),UiTheme.GREEN));
        for(var incident:snapshot.recentIncidents()) {
            JPanel row=event(DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(incident.occurredAt()),
                    UiText.incidentTitle(language,incident.type()),UiText.incidentMessage(language,incident),UiTheme.AMBER);
            row.putClientProperty("incident",incident.id());append(eventRows,row);
            JSeparator separator=new JSeparator();separator.setMaximumSize(new Dimension(Integer.MAX_VALUE,1));eventRows.add(separator);
        }
        zones=scroll(zoneRows,"overview.zones.scroll");events=scroll(eventRows,"overview.events.scroll");
        JPanel left=card("panel.zones","panel.zones.subtitle",zones,legend);
        JPanel right=card("panel.events","panel.events.subtitle",events,null);
        int height=Math.max(280,Math.min(400,left.getInsets().top+left.getInsets().bottom+left.getComponent(0).getPreferredSize().height+12+zoneRows.getPreferredSize().height+legend.getPreferredSize().height+12));
        setPreferredSize(new Dimension(1000,height));setMinimumSize(new Dimension(0,height));setMaximumSize(new Dimension(Integer.MAX_VALUE,height));
        add(left);add(right);
    }
    /** Saves the top visible event identity rather than its changing index. 中文：保存顶部事件编号，不依赖变化的列表序号。 */
    void capture() {
        state.zoneY=zones.getViewport().getViewPosition().y;state.eventY=events.getViewport().getViewPosition().y;state.event=null;state.offset=0;
        if(state.eventY==0)return;
        for(Component component:eventRows.getComponents())if(component instanceof JComponent row&&row.getClientProperty("incident") instanceof String id
                &&row.getY()+row.getHeight()>state.eventY){state.event=id;state.offset=state.eventY-row.getY();break;}
    }
    /** Restores once after actual viewport bounds exist. 中文：实际视口尺寸确定后仅恢复一次位置。 */
    @Override public void doLayout() {
        super.doLayout();
        for(Component card:getComponents())((Container)card).doLayout();
        layoutScroll(zones,zoneRows);layoutScroll(events,eventRows);
        if(!restore||events.getViewport().getHeight()<=0)return;
        restore=false;int target=state.eventY;
        if(state.event!=null)for(Component component:eventRows.getComponents())if(component instanceof JComponent row&&state.event.equals(row.getClientProperty("incident"))){target=row.getY()+state.offset;break;}
        position(events,target);position(zones,state.zoneY);
    }
    /** Lays out content without stretching individual rows. 中文：布局内容但不拉伸单行。 */
    private static void layoutScroll(JScrollPane scroll,Rows rows){scroll.doLayout();Dimension extent=scroll.getViewport().getExtentSize();rows.setSize(extent.width,Math.max(extent.height,rows.getPreferredSize().height));rows.doLayout();}
    /** Clamps a saved position to the available content. 中文：将保存位置限制在有效内容范围内。 */
    private static void position(JScrollPane scroll,int y){scroll.getViewport().setViewPosition(new Point(0,Math.max(0,Math.min(y,scroll.getViewport().getViewSize().height-scroll.getViewport().getExtentSize().height))));}
    /** Adds one content-height row. 中文：添加按内容限高的行。 */
    private static void append(Rows rows,JComponent row){row.setAlignmentX(LEFT_ALIGNMENT);int height=row.getPreferredSize().height;row.setMinimumSize(new Dimension(0,height));row.setMaximumSize(new Dimension(Integer.MAX_VALUE,height));rows.add(row);}
    /** Creates an independent borderless vertical viewport. 中文：创建独立、无边框的纵向视口。 */
    private static JScrollPane scroll(Rows rows,String name){JScrollPane pane=new JScrollPane(rows,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);pane.setName(name);pane.setBorder(BorderFactory.createEmptyBorder());pane.getViewport().setBackground(UiTheme.SURFACE);pane.getVerticalScrollBar().setUnitIncrement(24);pane.setMinimumSize(new Dimension(0,0));return pane;}
    /** Keeps headings and optional legend outside the scrollable body. 中文：标题和可选图例固定在滚动列表之外。 */
    private JPanel card(String title,String subtitle,JScrollPane scroll,JPanel legend){JPanel card=new JPanel(new BorderLayout(0,12));card.setBackground(UiTheme.SURFACE);card.setBorder(UiTheme.cardBorder(16,18,16,18));JPanel heading=new JPanel(new BorderLayout(0,4));heading.setOpaque(false);heading.add(label(text(title),14,UiTheme.INK,true),BorderLayout.NORTH);heading.add(label(text(subtitle),9,UiTheme.MUTED,false),BorderLayout.CENTER);card.add(heading,BorderLayout.NORTH);card.add(scroll,BorderLayout.CENTER);if(legend!=null)card.add(legend,BorderLayout.SOUTH);return card;}
    /** Renders one complete event with a tooltip for clipped text. 中文：绘制完整事件，截短文字可通过提示查看。 */
    private JPanel event(String time,String title,String detail,Color color){JPanel row=new JPanel(new BorderLayout(10,0));row.setOpaque(false);row.setBorder(BorderFactory.createEmptyBorder(8,0,8,0));row.add(label("●",10,color,true),BorderLayout.WEST);JPanel copy=new JPanel(new BorderLayout(0,5));copy.setOpaque(false);copy.add(label(title,11,UiTheme.INK,true),BorderLayout.NORTH);copy.add(label(detail,10,UiTheme.MUTED,false),BorderLayout.CENTER);row.add(copy,BorderLayout.CENTER);row.add(label(time,10,UiTheme.MUTED,false),BorderLayout.EAST);return row;}
    /** Creates consistently styled text with its full value available. 中文：创建统一样式文字并保留完整提示。 */
    private static JLabel label(String value,int size,Color color,boolean bold){JLabel label=new JLabel(value);label.setFont(new Font(UiTheme.FONT_FAMILY,bold?Font.BOLD:Font.PLAIN,size));label.setForeground(color);label.setToolTipText(value);return label;}
    /** Reads the existing bilingual copy. 中文：复用已有中英文文案。 */
    private String text(String key){return UiText.text(language,key);}
    /** Tracks viewport width while preserving natural row heights. 中文：随视口宽度排布，保持行的自然高度。 */
    private static final class Rows extends JPanel implements Scrollable {
        /** Builds an opaque vertical body. 中文：构建纵向列表。 */
        Rows(){setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setBackground(UiTheme.SURFACE);}
        /** Reports content size. 中文：报告内容尺寸。 */
        @Override public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        /** Scrolls a readable text step. 中文：按可读文字步长滚动。 */
        @Override public int getScrollableUnitIncrement(Rectangle r,int orientation,int direction){return 24;}
        /** Keeps context during page scrolling. 中文：翻页滚动保留上下文。 */
        @Override public int getScrollableBlockIncrement(Rectangle r,int orientation,int direction){return Math.max(24,r.height-24);}
        /** Avoids horizontal scrolling. 中文：避免横向滚动。 */
        @Override public boolean getScrollableTracksViewportWidth(){return true;}
        /** Leaves surplus space below the rows. 中文：多余空间留在行的下方。 */
        @Override public boolean getScrollableTracksViewportHeight(){return getParent()!=null&&getPreferredSize().height<getParent().getHeight();}
    }
}

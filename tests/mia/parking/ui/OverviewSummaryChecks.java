/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.AirportXmlFixture;

/** Geometry and reading-position checks for bounded overview cards.
 * 中文：验证总览卡片限高几何及阅读位置。 */
public final class OverviewSummaryChecks {
    private static int checks;
    /** Utility entry. 中文：测试入口不实例化。 */
    private OverviewSummaryChecks() { }
    /** Exercises both XMLs and a larger zone list on Swing. 中文：在 Swing 中验证两套 XML 及更多分区。 */
    public static void main(String[] args)throws Exception {
        for(String name:List.of("mia","regional")){
            AirportLayout airport=AirportXmlFixture.read(Path.of("config/"+name+".xml"));
            SwingUtilities.invokeAndWait(()->check(airport,name));
        }
        System.out.println("PASS: "+checks+" overview summary geometry, event scrolling and reading anchor assertions");
    }
    /** Checks bounded height, all rows and preserved anchors. 中文：检查限高、完整列表及滚动锚点。 */
    private static void check(AirportLayout airport,String name){
        var zones=airport.zones().stream().map(z->new ZoneSnapshot(z.id(),24,6)).toList();
        for(UiLanguage language:UiLanguage.values())for(int width:new int[]{1872,1312,1032}){
            int expectedHeight=-1;
            for(int count:new int[]{0,2,80}){
                var state=new OverviewSummaryPanel.State();var panel=new OverviewSummaryPanel(airport,snapshot(zones,count),language,state);size(panel,width);
                if(expectedHeight<0)expectedHeight=panel.getHeight();require(panel.getHeight()==expectedHeight,"events never change card height");
                require(panel.getHeight()>=280&&panel.getHeight()<=400,"bounded card height");
                var eventScroll=find(panel,"overview.events.scroll");var zoneScroll=find(panel,"overview.zones.scroll");
                require(zoneScroll.getViewport().getViewSize().height<=zoneScroll.getViewport().getExtentSize().height,"all ordinary zones fit");
                require(eventScroll.getHorizontalScrollBar().isVisible()==false,"no horizontal scroll");
                require(eventScroll.getVerticalScrollBar().isVisible()==(count==80),"event scrollbar only when needed");
                var eventRows=components(eventScroll,JPanel.class).stream().filter(row->row.getClientProperty("incident")!=null).toList();
                require(eventRows.size()==count,"all event data remains available");
                require(eventRows.stream().allMatch(row->row.getWidth()<=eventScroll.getViewport().getExtentSize().width),"event times remain inside viewport beside scrollbar");
                for(var row:components(panel,JPanel.class))if("overview.zone.row".equals(row.getName())){
                    require(row.getHeight()<65,"zone row stays compact");
                    JProgressBar bar=components(row,JProgressBar.class).getFirst();require(bar.getHeight()==8,"8px progress bar");
                }
                if(count==80){
                    eventScroll.getViewport().setViewPosition(new Point(0,430));panel.capture();String anchor=state.event;int offset=state.offset;
                    require(anchor!=null,"top event anchor captured");
                    var old=snapshot(zones,80);var incidents=new ArrayList<>(old.recentIncidents());incidents.addFirst(new Incident("new",Incident.Type.PATROL_REPORT,"new event",null,null,null,Instant.now(),false));
                    var updated=new DashboardSnapshot(old.capturedAt(),zones,List.of(),incidents,0);
                    var next=new OverviewSummaryPanel(airport,updated,language==UiLanguage.CHINESE?UiLanguage.ENGLISH:UiLanguage.CHINESE,state);size(next,width);next.capture();
                    require(anchor.equals(state.event)&&offset==state.offset,"new event and language change preserve visible event");
                    find(next,"overview.events.scroll").getViewport().setViewPosition(new Point(0,0));next.capture();
                    var top=new OverviewSummaryPanel(airport,updated,language,state);size(top,width);require(find(top,"overview.events.scroll").getViewport().getViewPosition().y==0,"top remains at newest event");
                    render(panel,name+"-"+language+"-"+width);
                }
            }
        }
        var many=new ArrayList<ZoneSnapshot>();for(int i=0;i<20;i++)many.add(new ZoneSnapshot("LONG-ZONE-"+i,10,3));
        var panel=new OverviewSummaryPanel(airport,snapshot(many,100),UiLanguage.CHINESE,new OverviewSummaryPanel.State());size(panel,1032);
        require(panel.getHeight()==400&&find(panel,"overview.zones.scroll").getVerticalScrollBar().isVisible(),"many zones scroll at max height");
        var empty=new OverviewSummaryPanel(airport,snapshot(List.of(),0),UiLanguage.CHINESE,new OverviewSummaryPanel.State());size(empty,1032);require(empty.getHeight()==280,"empty stays compact");
    }
    /** Builds deterministic event data, without business writes. 中文：构建确定性事件，不写业务数据。 */
    private static DashboardSnapshot snapshot(List<ZoneSnapshot> zones,int count){var events=new ArrayList<Incident>();for(int i=0;i<count;i++)events.add(new Incident("event-"+i,Incident.Type.PARKING_TIMEOUT,"timeout",null,null,null,Instant.parse("2026-12-12T02:38:00Z").minusSeconds(i),false));return new DashboardSnapshot(Instant.now(),zones,List.of(),events,0);}
    /** Applies real viewport sizes and nested layouts. 中文：应用真实视口尺寸及嵌套布局。 */
    private static void size(OverviewSummaryPanel panel,int width){panel.setSize(width,panel.getPreferredSize().height);layout(panel);}
    /** Recursively lays out containers. 中文：递归排列容器。 */
    private static void layout(Container root){root.doLayout();for(Component child:root.getComponents())if(child instanceof Container container)layout(container);}
    /** Finds a named scroll pane. 中文：查找命名滚动面板。 */
    private static JScrollPane find(Container root,String name){return components(root,JScrollPane.class).stream().filter(c->name.equals(c.getName())).findFirst().orElseThrow();}
    /** Collects matching component types. 中文：收集匹配类型的组件。 */
    private static <T> List<T> components(Container root,Class<T> type){var result=new ArrayList<T>();for(Component child:root.getComponents()){if(type.isInstance(child))result.add(type.cast(child));if(child instanceof Container c)result.addAll(components(c,type));}return result;}
    /** Saves reviewable card renders. 中文：保存可复核的卡片截图。 */
    private static void render(JPanel panel,String name){try{var image=new BufferedImage(panel.getWidth(),panel.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setColor(UiTheme.BACKGROUND);g.fillRect(0,0,image.getWidth(),image.getHeight());panel.printAll(g);g.dispose();ImageIO.write(image,"png",Path.of("out/checks/summary-"+name+".png").toFile());}catch(Exception failure){throw new IllegalStateException(failure);}}
    /** Counts behavioral assertions. 中文：统计行为断言。 */
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}

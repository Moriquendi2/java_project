/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import mia.parking.core.domain.*;
import mia.parking.core.domain.AirportLayout.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Checks real XML/SQL topology, transformed interactions and clock-driven cars on rendered roads.
 * 中文：验证真实 XML/SQL 拓扑、缩放点击和固定时钟下车辆沿绘制道路运动。
 */
public final class OverviewChecks {
    private static int assertions;
    /** Utility test entry point. 中文：测试入口不创建实例。 */
    private OverviewChecks() { }

    /** Optional arguments are existing test-database configurations; all JDBC access is read-only.
     * 中文：可传已有测试库配置，所有 JDBC 操作只读。
     */
    public static void main(String[] args) throws Exception {
        List<AirportLayout> layouts=new ArrayList<>();
        if(args.length==0){layouts.add(AirportXmlFixture.read(Path.of("config/mia.xml")));
            layouts.add(AirportXmlFixture.read(Path.of("config/regional.xml")));layouts.add(edgeCases(14));layouts.add(edgeCases(0));}
        else for(String arg:args){
            Path config=Path.of(arg);Properties properties=new Properties();
            try(var input=Files.newInputStream(config)){properties.load(input);}
            require(properties.getProperty("jdbc.url","").matches("jdbc:mysql://[^/]+/[A-Za-z0-9_]+_test(?:\\?.*)?"),"explicit test schema");
            var clock=new SimulationClock(Instant.parse("2026-12-11T08:00:00Z"));
            layouts.add(new JdbcParkingRepository(config,clock).loadAirportLayout());
        }
        SwingUtilities.invokeAndWait(()->{try{for(AirportLayout layout:layouts)check(layout,args.length==0?"xml":"sql");}
            catch(Exception failure){throw new RuntimeException(failure);}});
        System.out.println("PASS: overview "+assertions+" assertions; "+layouts.size()+" airport layouts and screenshots.");
    }

    /** Verifies logical geometry, full-viewport fit and real callbacks in both languages.
     * 中文：验证逻辑几何、完整视口适配及两种语言下的真实回调。
     */
    private static void check(AirportLayout layout,String source) throws Exception {
        require(layout.geometry().isEmpty()&&layout.roads().isEmpty(),"exercise automatic rather than built-in polygon path");
        OverviewLayout geometry=new OverviewLayout(layout);geometry(layout,geometry);
        var clock=new SimulationClock(Instant.parse("2026-12-11T08:00:00Z"));
        var devices=new SimulatedDeviceGateway();devices.configure(layout,clock);
        DashboardSnapshot snapshot=snapshot(layout,clock.now());
        for(UiLanguage language:UiLanguage.values()){
            AirportMapPanel.State state=new AirportMapPanel.State();AtomicReference<String> action=new AtomicReference<>();
            var panel=new AirportMapPanel(layout,language,clock,state,new AirportMapPanel.Actions(
                    id->action.set("space:"+id),id->action.set("device:"+id),id->action.set("terminal:"+id),
                    id->action.set("gate:"+id),id->action.set("manage:"+id),()->action.set("help")));
            panel.update(snapshot,List.of(),devices.queryDevices());
            for(Dimension size:List.of(new Dimension(1920,1080),new Dimension(1360,850),new Dimension(1080,700))){
                render(panel,new Dimension(size.width-80,Math.min(680,size.height-180)),
                        "overview-"+source+"-"+layout.id()+"-"+language+"-"+size.width+".png");
                JScrollPane scroll=(JScrollPane)panel.getComponent(1);
                require(!scroll.getHorizontalScrollBar().isVisible()&&!scroll.getVerticalScrollBar().isVisible(),"overview fits one viewport");
                Rectangle2D fitted=transform(panel).createTransformedShape(new Rectangle2D.Double(0,0,geometry.width,geometry.height)).getBounds2D();
                require(fitted.getMinX()>=-.01&&fitted.getMinY()>=-.01&&fitted.getMaxX()<=canvas(panel).getWidth()+.01
                        &&fitted.getMaxY()<=canvas(panel).getHeight()+.01,"all world bounds fit canvas");
            }
            if(!geometry.terminals.isEmpty()){
                var terminal=geometry.terminals.values().iterator().next();Rectangle2D b=terminal.bounds();
                click(panel,b.getCenterX(),b.getCenterY());require(action.get().equals("terminal:"+terminal.terminal().id()),"terminal callback after scaling");
            }
            if(!geometry.gates.isEmpty()){
                var gate=geometry.gates.values().iterator().next();click(panel,gate.center().x,gate.center().y);
                require(action.get().equals("gate:"+gate.gate().id()),"gate callback");
                click(panel,gate.camera().x,gate.camera().y);require(action.get().equals("device:CAM-GATE-"+gate.gate().id()),"independent gate camera hit");
            }
            if(!geometry.zones.isEmpty()){
                var zone=geometry.zones.values().iterator().next();
                if(zone.spaceId()!=null){click(panel,zone.camera().x,zone.camera().y);require(action.get().equals("device:CAM-"+zone.spaceId()),"real representative camera hit");}
                hover(panel,zone.bounds().getCenterX(),zone.bounds().getCenterY());require(field(panel,"hover").equals("zone"+zone.zone().id()),"relation hover");
                click(panel,zone.badge().getCenterX(),zone.badge().getMaxY()-2);
                require(state.level==AirportMapPanel.Level.ZONE&&state.zoneId.equals(zone.zone().id()),"badge drills into actual zone");
                panel.update(snapshot,List.of(),devices.queryDevices());require(state.level==AirportMapPanel.Level.ZONE,"refresh retains level");
                if(zone.spaceId()!=null){String aisle=layout.space(zone.spaceId()).aisleCode();panel.showAisle(zone.zone().id(),aisle);
                    render(panel,new Dimension(1000,520),null);require(state.level==AirportMapPanel.Level.AISLE,"aisle available");}
                panel.showOverview();render(panel,new Dimension(1000,520),null);
                require(state.level==AirportMapPanel.Level.OVERVIEW&&state.scrollX==0&&state.scrollY==0,"return to full overview");
                var rebuilt=new AirportMapPanel(layout,language==UiLanguage.CHINESE?UiLanguage.ENGLISH:UiLanguage.CHINESE,clock,state,
                        new AirportMapPanel.Actions(id->{},id->{},id->{},id->{},id->{},()->{}));
                rebuilt.update(snapshot,List.of(),devices.queryDevices());render(rebuilt,new Dimension(1000,520),null);
                require(state.zoneId.equals(zone.zone().id()),"language reconstruction preserves last zone");
            }
            textBounds(panel);
            if(!layout.spaces().isEmpty())waitingMarker(panel,layout,geometry,clock,snapshot,devices,language,source);
        }
        if(!layout.spaces().isEmpty())animation(layout,geometry,clock,devices,snapshot,source);
    }

    /** Checks separate content envelopes and routes against all cards, including shared terminals.
     * 中文：检查独立内容空间，以及道路和关联线不会穿过卡片。
     */
    private static void geometry(AirportLayout airport,OverviewLayout geometry){
        List<Rectangle2D> cards=new ArrayList<>();geometry.terminals.values().forEach(n->cards.add(n.bounds()));
        geometry.zones.values().forEach(n->cards.add(n.bounds()));
        for(int i=0;i<cards.size();i++)for(int j=i+1;j<cards.size();j++)require(!cards.get(i).intersects(cards.get(j)),"cards do not overlap");
        require(geometry.terminals.size()==airport.terminals().size(),"shared terminals drawn once");
        require(geometry.connections.size()==airport.zones().stream().mapToInt(z->z.terminalIds().size()).sum(),"all and only configured relations");
        for(var zone:geometry.zones.values()){
            List<Rectangle2D> contents=List.of(zone.name(),zone.metrics(),zone.progress(),zone.badge());
            require(zone.badge().getCenterX()==zone.bounds().getCenterX()&&zone.badge().getMinY()<zone.bounds().getMaxY()
                    &&zone.badge().getMaxY()>zone.bounds().getMaxY(),"P straddles the road/zone connection");
            for(int i=0;i<contents.size();i++){if(i<3)require(zone.bounds().contains(contents.get(i)),"card contains content");
                for(int j=i+1;j<contents.size();j++)require(!contents.get(i).intersects(contents.get(j)),"name, badge, metrics, bar separated");}
        }
        for(List<Point2D> road:geometry.roads)for(int i=1;i<road.size();i++){
            Shape painted=new BasicStroke(40,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND).createStrokedShape(new Line2D.Double(road.get(i-1),road.get(i)));
            for(Rectangle2D card:cards){Area overlap=new Area(painted);overlap.intersect(new Area(card));require(overlap.isEmpty(),"painted road does not enter cards");}
        }
        for(var connection:geometry.connections)for(int i=1;i<connection.points().size();i++){
            Line2D line=new Line2D.Double(connection.points().get(i-1),connection.points().get(i));
            for(Rectangle2D card:cards){Rectangle2D inner=new Rectangle2D.Double(card.getX()+.01,card.getY()+.01,card.getWidth()-.02,card.getHeight()-.02);
                require(!line.intersects(inner),"relations stay outside card interiors");}
        }
        var repeat=new OverviewLayout(airport);require(new ArrayList<>(geometry.zones.keySet()).equals(new ArrayList<>(repeat.zones.keySet())),"stable zone order");
        if(airport.id().equals("REG-02"))require(new ArrayList<>(geometry.zones.keySet()).equals(List.of("P-NORTH","L2","STAFF","REMOTE")),"Regional follows destination relations");
    }

    /** Checks measured Unicode wrapping, including very long identifiers. 中文：检查含超长编号的 Unicode 实测换行。 */
    private static void textBounds(JPanel panel){
        FontMetrics font=panel.getFontMetrics(new Font(UiTheme.FONT_FAMILY,Font.BOLD,16));
        for(String name:List.of("International Terminal Parking","超长中文航站楼停车区域名称与更多说明😀😀😀","W".repeat(300))){
            List<String> lines=OverviewLayout.lines(name,font,152);require(lines.size()<=2,"at most two name lines");
            for(String line:lines)require(font.stringWidth(line)<=152,"name fits measured width");
        }
    }

    /** Samples actual painted car centres at fixed-clock progress in both directions.
     * 中文：在固定时钟进度下采样实际绘制车辆中心，覆盖进场、转弯及出场。
     */
    private static void animation(AirportLayout layout,OverviewLayout geometry,SimulationClock clock,
                                  SimulatedDeviceGateway devices,DashboardSnapshot snapshot,String source) throws Exception {
        Space space=layout.spaces().getFirst();List<Gate> entries=layout.gatesFor(space.id(),true),exits=layout.gatesFor(space.id(),false);
        for(boolean entry:List.of(true,false)){
            List<Gate> choices=entry?entries:exits;if(choices.isEmpty())continue;String gate=choices.getFirst().id();
            AirportMapPanel panel=new AirportMapPanel(layout,UiLanguage.CHINESE,clock,new AirportMapPanel.State(),
                    new AirportMapPanel.Actions(id->{},id->{},id->{},id->{},id->{},()->{}));
            List<Point2D> route=new ArrayList<>(geometry.route(gate,space.zoneId()));if(!entry)java.util.Collections.reverse(route);
            Method interpolate=AirportMapPanel.class.getDeclaredMethod("interpolate",List.class,double.class);interpolate.setAccessible(true);
            Instant start=Instant.parse("2026-12-11T08:00:00Z");
            var trip=new ScenarioSimulator.VehicleTrip("TEST-CAR","LAYOUT-01",UserCategory.OCCASIONAL,null,null,null,
                    space.id(),space.id(),space.zoneId(),10,10,entry?ScenarioSimulator.TripStage.ASSIGNED:ScenarioSimulator.TripStage.DEPARTING,
                    start,gate,gate,start,start.plusSeconds(1200),ScenarioSimulator.TravelWaitReason.NONE);
            panel.update(snapshot,List.of(trip),devices.queryDevices());
            for(double progress:List.of(0.0,.2,.5,.8,.98,1.0)){
                clock.restore(start.plusMillis((long)(progress*1200000)));
                BufferedImage frame=render(panel,new Dimension(1280,650),progress==.5?"overview-"+source+"-"+layout.id()+"-car-"+(entry?"in":"out")+".png":null);
                double[] pose=(double[])interpolate.invoke(panel,route,progress);
                Point2D expected=transform(panel).transform(new Point2D.Double(pose[0],pose[1]),null);
                java.awt.Point pixel=SwingUtilities.convertPoint(canvas(panel),(int)Math.round(expected.getX()),(int)Math.round(expected.getY()),panel);
                require(nearColor(frame,pixel,entry?UiTheme.AMBER:UiTheme.BLUE),"painted car follows displayed road at "+progress+" entry="+entry);
                Rectangle2D carEnvelope=new Rectangle2D.Double(pose[0]-18,pose[1]-18,36,36);
                for(var zone:geometry.zones.values())require(!carEnvelope.intersects(zone.bounds()),"car envelope stays outside zone text");
                for(var zone:geometry.zones.values())require(!carEnvelope.intersects(zone.badge()),"car does not cover P at entrance");
            }
        }
    }

    /** Finds a body-colour pixel near the antialiased car centre. 中文：在抗锯齿车辆中心附近查找车身颜色。 */
    private static boolean nearColor(BufferedImage image,java.awt.Point point,Color color){
        for(int y=Math.max(0,point.y-2);y<=Math.min(image.getHeight()-1,point.y+2);y++)
            for(int x=Math.max(0,point.x-2);x<=Math.min(image.getWidth()-1,point.x+2);x++)if((image.getRGB(x,y)&0xffffff)==(color.getRGB()&0xffffff))return true;
        return false;
    }

    /** Checks the visible fault marker and localized tooltip without fabricating a parked state.
     * 中文：检查故障车辆标记及本地化提示，不伪造已入位状态。
     */
    private static void waitingMarker(AirportMapPanel panel,AirportLayout layout,OverviewLayout geometry,SimulationClock clock,
                                      DashboardSnapshot snapshot,SimulatedDeviceGateway devices,UiLanguage language,String source) throws Exception {
        Space space=layout.spaces().getFirst();var gates=layout.gatesFor(space.id(),true);if(gates.isEmpty())return;
        Instant start=clock.now().minusSeconds(60);
        var trip=new ScenarioSimulator.VehicleTrip("WAIT","WAITING-CAR",UserCategory.OCCASIONAL,null,null,null,
                space.id(),null,space.zoneId(),1,0,ScenarioSimulator.TripStage.ASSIGNED,start,gates.getFirst().id(),null,start,
                clock.now(),ScenarioSimulator.TravelWaitReason.DEVICE_OFFLINE);
        panel.showOverview();panel.update(snapshot,List.of(trip),devices.queryDevices());
        BufferedImage frame=render(panel,new Dimension(1000,520),"overview-"+source+"-"+layout.id()+"-waiting-"+language+".png");
        Point2D endpoint=geometry.zones.get(space.zoneId()).entrance();Point2D screen=transform(panel).transform(endpoint,null);
        java.awt.Point pixel=SwingUtilities.convertPoint(canvas(panel),(int)Math.round(screen.getX()),(int)Math.round(screen.getY()),panel);
        require(nearColor(frame,pixel,UiTheme.RED),"blocked vehicle is red rather than an unexplained yellow car");
        MouseEvent event=new MouseEvent(canvas(panel),MouseEvent.MOUSE_MOVED,0,0,(int)Math.round(screen.getX()),(int)Math.round(screen.getY()),0,false);
        require(canvas(panel).getToolTipText(event).contains(UiText.text(language,"vehicle.wait.device_offline")),"localized physical-device wait tooltip");
    }

    /** Builds consistent occupied spaces and counts solely for visual fixtures. 中文：仅为视觉样例生成一致的占用车位与统计。 */
    private static DashboardSnapshot snapshot(AirportLayout layout,Instant now){
        var spaces=new ArrayList<ParkingSpace>();var zones=new ArrayList<ZoneSnapshot>();int index=0;
        for(Zone zone:layout.zones()){
            List<Space> definitions=layout.spaces().stream().filter(s->s.zoneId().equals(zone.id())).toList();
            int occupied=Math.min(definitions.size(),++index*3);zones.add(new ZoneSnapshot(zone.id(),definitions.size(),occupied));
            for(int i=0;i<definitions.size();i++){ParkingSpace initial=definitions.get(i).initialState();
                spaces.add(i>=occupied?initial:new ParkingSpace(initial.id(),initial.zoneId(),initial.label(),initial.category(),initial.accessible(),initial.charging(),true,ParkingSpaceStatus.OCCUPIED,"CHECK-"+i));}
        }
        return new DashboardSnapshot(now,zones,spaces,List.of(),0);
    }

    /** Creates crowded many-to-many, long-name, unserved-terminal and empty-zone fixtures.
     * 中文：创建密集多对多、长名称、无关联航站楼及空分区样例。
     */
    private static AirportLayout edgeCases(int count){
        List<Terminal> terminals=List.of(new Terminal("T1","International Terminal With A Very Long Name"),new Terminal("T2","国内航站楼与转机综合服务大厅"),new Terminal("T3","Unused terminal"));
        List<Zone> zones=new ArrayList<>();for(int i=0;i<count;i++)zones.add(new Zone("Z"+i,"Long parking zone name "+i+" with additional information",i%3==0?List.of():List.of("T1","T2")));
        return new AirportLayout("EDGE-"+count,"Edge cases",terminals,zones,List.of(new Gate("G","Entrance and exit with a long configured name",GateType.BOTH)),List.of(),Map.of(),Map.of(),Map.of(),List.of());
    }

    /** Lays out real Swing components and optionally writes a reviewable image. 中文：布局真实 Swing 组件并按需保存检查图片。 */
    private static BufferedImage render(JPanel panel,Dimension size,String name) throws Exception {
        panel.setSize(size);layoutTree(panel);BufferedImage image=new BufferedImage(size.width,size.height,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();panel.printAll(g);g.dispose();
        if(name!=null){Path output=Path.of("out/checks");Files.createDirectories(output);ImageIO.write(image,"png",output.resolve(name).toFile());}return image;
    }
    /** Recurses through Swing layout managers. 中文：递归调用 Swing 布局管理器。 */
    private static void layoutTree(Container container){container.doLayout();for(Component child:container.getComponents())if(child instanceof Container nested)layoutTree(nested);}
    /** Returns the actual map canvas. 中文：取得真实地图画布。 */
    private static JComponent canvas(AirportMapPanel panel){return (JComponent)((JScrollPane)panel.getComponent(1)).getViewport().getView();}
    /** Reads a private integration seam. 中文：读取私有集成检查点。 */
    private static Object field(Object object,String name) throws Exception {Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}
    /** Reads the exact paint transform. 中文：读取真实绘图变换。 */
    private static AffineTransform transform(AirportMapPanel panel) throws Exception {return (AffineTransform)field(panel,"transform");}
    /** Dispatches an actual canvas click through the current transform. 中文：通过当前坐标变换分派画布点击。 */
    private static void click(AirportMapPanel panel,double x,double y) throws Exception {
        Point2D p=transform(panel).transform(new Point2D.Double(x,y),null);JComponent canvas=canvas(panel);
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_CLICKED,0,0,(int)Math.round(p.getX()),(int)Math.round(p.getY()),1,false,MouseEvent.BUTTON1));
    }
    /** Dispatches hover to verify relation emphasis. 中文：分派悬停验证关联强调。 */
    private static void hover(AirportMapPanel panel,double x,double y) throws Exception {
        Point2D p=transform(panel).transform(new Point2D.Double(x,y),null);JComponent canvas=canvas(panel);
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_MOVED,0,0,(int)p.getX(),(int)p.getY(),0,false));
    }
    /** Fails a behavioural assertion. 中文：行为条件不满足时立即失败。 */
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
}

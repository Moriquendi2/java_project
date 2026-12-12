/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import mia.parking.core.DemoParkingControlService;
import mia.parking.core.domain.*;
import mia.parking.core.port.DeviceSpaceStatus;
import mia.parking.infrastructure.persistence.InMemoryParkingRepository;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Offscreen Swing integration checks and reviewable screenshots.
 * 中文：离屏 Swing 集成检查及可供人工检查的界面截图。
 */
public final class ViewChecks {
    /** Prevents utility construction. 中文：禁止创建检查工具实例。 */
    private ViewChecks() { }

    /** Runs all Swing checks on the EDT. 中文：在 Swing 事件线程执行所有界面检查。 */
    public static void run() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SimulationClock clock = new SimulationClock(Instant.parse("2026-12-03T02:00:00Z"));
            InMemoryParkingRepository repository = new InMemoryParkingRepository(DemoAirports.mia(), clock);
            SimulatedDeviceGateway devices = new SimulatedDeviceGateway();
            repository.loadSpaces().forEach(space -> devices.reportSpaceStatus(new DeviceSpaceStatus(space.id(), true, false, null)));
            DemoParkingControlService service = new DemoParkingControlService(repository, new InMemorySnapshotStore(), clock, devices);
            try (ScenarioSimulator simulator = new ScenarioSimulator(service, devices, clock)) {
                simulator.configure(new SimulationSettings(30, 8, 30, 3, 4, 33, 34, 33, 0, SimulationSettings.Anomaly.NONE));
                for (int i = 0; i < 14; i++) {
                    EntryResult entry = simulator.registerVehicle(new EntryRequest("UI-" + i, "CAR", UserCategory.OCCASIONAL,
                            null, "WEST", "MI208", "3", "MIA AIR", Duration.ofMinutes(i == 0 ? 2 : 60), false, false,
                            List.of("A", "B", "C").get(i % 3)));
                    if (i < 12) simulator.confirmArrival(entry.sessionId());
                }
                clock.advance(Duration.ofMinutes(3));
                service.checkTimeouts();
                service.setSpaceEnabled("A-X12", false);
                ControlCenterView view = new ControlCenterView(service, devices, clock, simulator);
                pause(view);
                try {
                    EntryResult external=service.handleEntry(new EntryRequest("EXTERNAL-42","CAR",UserCategory.SUBSCRIBER,"SUB-EXTERNAL","WEST","EXT42","1","External Air",Duration.ofHours(1),false,false));
                    Method businessDetails=ControlCenterView.class.getDeclaredMethod("sessionDetails",ParkingSession.class);businessDetails.setAccessible(true);
                    ParkingSession externalSession=service.getActiveSessions().stream().filter(v->v.id().equals(external.sessionId())).findFirst().orElseThrow();
                    require(((String)businessDetails.invoke(view,externalSession)).contains("SUB-EXTERNAL"),"non-simulator subscription visible in session details");
                    navigation(view);
                    view.restorePresentation(UiLanguage.CHINESE, "vehicles");
                    JTextField plate = fields(view).stream().filter(field -> "MIA-5826".equals(field.getText())).findFirst().orElseThrow();
                    plate.setText("DRAFT-123");
                    refresh(view);
                    require(fields(view).contains(plate) && plate.getText().equals("DRAFT-123"), "vehicle editor preserved across refresh");
                    view.restorePresentation(UiLanguage.ENGLISH, "vehicles");
                    require(fields(view).stream().anyMatch(field -> "DRAFT-123".equals(field.getText())), "vehicle draft preserved across language switch");
                    view.restorePresentation(UiLanguage.CHINESE, "security");
                    javax.swing.JTextArea note = patrolNote(view);
                    note.setText("PATROL-DRAFT");
                    service.reportPatrolFinding(new PatrolReport(null, null, Incident.Type.PATROL_REPORT, "A new patrol message", clock.now()));
                    refresh(view);
                    require(components(view,javax.swing.JTextArea.class).contains(note) && note.getText().equals("PATROL-DRAFT"), "patrol editor preserved while new alert arrives");
                    for (String module : List.of("dashboard", "spaces", "logs", "simulation", "devices", "vehicles", "security", "backup")) {
                        view.restorePresentation(UiLanguage.CHINESE, module);
                        render(view, new Dimension(1360, 850), "visual-" + module + "-zh.png");
                        view.restorePresentation(UiLanguage.ENGLISH, module);
                        render(view, new Dimension(1080, 700), "visual-" + module + "-en-small.png");
                    }
                    AirportLayout base=service.getAirportLayout();
                    var partial=new AirportLayout(base.id(),base.name(),base.terminals(),base.zones(),base.gates(),base.spaces(),base.terminalDistances(),base.gateDistances(),
                            java.util.Map.of("terminal:1",new AirportLayout.MapNode(List.of(),new AirportLayout.Point(.2,.1))),List.of());
                    var partialMap=new AirportMapPanel(partial,UiLanguage.CHINESE,clock,new AirportMapPanel.State(),new AirportMapPanel.Actions(id->{},id->{},id->{},id->{},id->{},()->{}));
                    partialMap.update(service.getDashboardSnapshot(),simulator.activeTrips(),devices.queryDevices());render(partialMap,new Dimension(1100,700),"visual-partial-geometry.png");
                    mapInteraction(view,clock,service,simulator);
                    inventoryInteraction(view,clock,service);
                    layout(simulator.layout());
                    regionalAndScale();
                } catch (Exception failure) { throw new RuntimeException(failure); }
                finally { view.stop(); }
            }
        });
    }

    /** Checks drill-down, transformed hits and state preservation with the real map component.
     * 中文：检查真实地图的逐级查看、变换后命中及状态保持。
     */
    private static void mapInteraction(ControlCenterView view,SimulationClock clock,DemoParkingControlService service,ScenarioSimulator simulator) throws Exception {
        view.restorePresentation(UiLanguage.CHINESE,"dashboard");
        Field field=ControlCenterView.class.getDeclaredField("dashboardMap");field.setAccessible(true);
        AirportMapPanel map=(AirportMapPanel)field.get(view);
        render(view,new Dimension(1360,850),"visual-map-overview.png");
        JScrollPane panoramaScroll=components(map,JScrollPane.class).getFirst();
        require(panoramaScroll.getViewport().getViewSize().height<=panoramaScroll.getViewport().getExtentSize().height+1,"panorama fits its viewport without clipping the airport");
        Field stateField=AirportMapPanel.class.getDeclaredField("state");stateField.setAccessible(true);
        AirportMapPanel.State state=(AirportMapPanel.State)stateField.get(map);
        require(components(map,JButton.class).stream().noneMatch(b->List.of("-","+").contains(b.getText())),"continuous zoom controls removed");
        button(map,"放大分区").doClick(0);require(state.level==AirportMapPanel.Level.ZONE&&state.zoneId.equals("A"),"focus selects first real nonempty zone");
        map.showOverview();render(view,new Dimension(1360,850),"visual-map-overview.png");
        clickWorld(map,572,315);require(state.level==AirportMapPanel.Level.ZONE&&state.zoneId.equals("B"),"polygon hit opens zone B");
        render(view,new Dimension(1360,850),"visual-map-zone.png");
        clickWorld(map,90,190);require(state.level==AirportMapPanel.Level.AISLE&&state.aisle.equals("X"),"aisle hit opens aisle X");
        refresh(view);view.restorePresentation(UiLanguage.ENGLISH,"dashboard");
        map=(AirportMapPanel)field.get(view);require(state.level==AirportMapPanel.Level.AISLE&&state.zoneId.equals("B"),"map level survives refresh and language change");
        render(view,new Dimension(1080,700),"visual-map-aisle-small.png");
        Field transformField=AirportMapPanel.class.getDeclaredField("transform");transformField.setAccessible(true);
        var transform=(java.awt.geom.AffineTransform)transformField.get(map);
        var point=transform.transform(new java.awt.geom.Point2D.Double(169,210),null);
        Method hit=AirportMapPanel.class.getDeclaredMethod("hit",java.awt.Point.class);hit.setAccessible(true);
        Object target=hit.invoke(map,new java.awt.Point((int)point.getX(),(int)point.getY()));
        require(target!=null&&target.toString().contains("B-X01"),"auto-fit space uses the drawn hit shape");
        Component canvas=components(map,JPanel.class).stream().filter(c->c.getClass().getName().endsWith("$Canvas")).findFirst().orElseThrow();
        require(canvas.getMouseWheelListeners().length==0,"wheel no longer scales map");
        button(map,"Manage Zone").doClick(0);assertNavigation(view,"spaces");
        Field zone=ControlCenterView.class.getDeclaredField("selectedZoneId");zone.setAccessible(true);require(zone.get(view).equals("B"),"map management preserves selected zone");
        button(view,"Back to Topology").doClick(0);assertNavigation(view,"dashboard");map=(AirportMapPanel)field.get(view);
        require(state.level==AirportMapPanel.Level.ZONE&&state.zoneId.equals("B"),"inventory returns to same zone map");
        map.showOverview();button(map,"Open Zone").doClick(0);require(state.zoneId.equals("B"),"focus remembers last zone instead of a fixed identifier");
    }

    /** Sends component-level clicks through the map's screen transform. 中文：通过地图屏幕变换发送组件级点击。 */
    private static void clickWorld(AirportMapPanel map,int x,int y) throws Exception {
        Field field=AirportMapPanel.class.getDeclaredField("transform");field.setAccessible(true);
        var point=((java.awt.geom.AffineTransform)field.get(map)).transform(new java.awt.geom.Point2D.Double(x,y),null);
        Component canvas=components(map,JPanel.class).stream().filter(c->c.getClass().getName().endsWith("$Canvas")).findFirst().orElseThrow();
        long when=System.currentTimeMillis();canvas.dispatchEvent(new java.awt.event.MouseEvent(canvas,java.awt.event.MouseEvent.MOUSE_CLICKED,when,0,(int)point.getX(),(int)point.getY(),1,false,java.awt.event.MouseEvent.BUTTON1));
    }

    /** Exercises full-width layout, grid hits, filtering and keyboard-compatible selection.
     * 中文：检查全宽布局、网格命中、筛选及选择状态。
     */
    private static void inventoryInteraction(ControlCenterView view,SimulationClock clock,DemoParkingControlService service) throws Exception {
        Field field=ControlCenterView.class.getDeclaredField("spaceInventory");field.setAccessible(true);
        Field zones=ControlCenterView.class.getDeclaredField("spaceZoneButtons");zones.setAccessible(true);
        for(UiLanguage language:UiLanguage.values())for(Dimension size:List.of(new Dimension(1360,850),new Dimension(1080,700))){
            view.restorePresentation(language,"spaces");render(view,size,"visual-inventory-"+language+"-"+size.width+".png");
            SpaceInventoryPanel inventory=(SpaceInventoryPanel)field.get(view);JPanel cards=(JPanel)zones.get(view);
            Container card=inventory.getParent(),page=card.getParent();
            require(card.getX()==cards.getX()&&card.getWidth()==cards.getWidth(),"inventory and zone cards share full-width edges");
            require(card.getX()==page.getInsets().left&&card.getWidth()>size.width-120,"inventory does not shift into right half");
            require(cards.getComponent(0).getY()==cards.getComponent(1).getY()&&cards.getComponent(0).getHeight()==148,"MIA zone cards stay in one compact row");
            require(components(inventory,AirportMapPanel.class).isEmpty(),"inventory is a compact grid rather than a nested map");
            JPanel toolbar=(JPanel)card.getComponent(0);require(components(toolbar,JTextField.class).stream().allMatch(c->SwingUtilities.convertRectangle(c.getParent(),c.getBounds(),toolbar).x>=0),"filters stay inside toolbar");
        }
        AtomicReference<String> opened=new AtomicReference<>();var state=new SpaceInventoryPanel.State();
        var inventory=new SpaceInventoryPanel(service.getAirportLayout(),"A",UiLanguage.CHINESE,clock,state,opened::set);inventory.update(service.getDashboardSnapshot());
        render(inventory,new Dimension(1100,300),"visual-inventory-grid.png");
        Field gridField=SpaceInventoryPanel.class.getDeclaredField("grid");gridField.setAccessible(true);Component grid=(Component)gridField.get(inventory);
        java.awt.Point point=new java.awt.Point(120,20);grid.dispatchEvent(new java.awt.event.MouseEvent(grid,java.awt.event.MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,point.x,point.y,1,false,java.awt.event.MouseEvent.BUTTON1));
        require("A-X01".equals(opened.get())&&"A-X01".equals(state.selectedId),"tile click opens the actual space");
        opened.set(null);inventory.setFilter("NO-MATCH","all","all","all");
        grid.dispatchEvent(new java.awt.event.MouseEvent(grid,java.awt.event.MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,point.x,point.y,1,false,java.awt.event.MouseEvent.BUTTON1));
        require(opened.get()==null,"filtered tile cannot open details");
        Method matches=SpaceInventoryPanel.class.getDeclaredMethod("matches",ParkingSpace.class);matches.setAccessible(true);
        ParkingSpace original=service.getSpaceDetails("A-X01").orElseThrow();
        inventory.setFilter(original.id(),"all","all",original.category().name());require((Boolean)matches.invoke(inventory,original),"actual category and identifier filtering match");
        inventory.setFilter("","DISABLED","all","all");require(!(Boolean)matches.invoke(inventory,original),"status filter excludes active space");
        inventory.setFilter("","all","accessible","all");require((Boolean)matches.invoke(inventory,original)==original.accessible(),"accessible filter follows business data");
        var empty=new SpaceInventoryPanel(service.getAirportLayout(),"EMPTY",UiLanguage.CHINESE,clock,new SpaceInventoryPanel.State(),id->{});
        empty.update(service.getDashboardSnapshot());render(empty,new Dimension(1000,140),"visual-inventory-empty.png");
    }

    /** Renders a different airport and a ten-thousand-space layout without native per-row controls.
     * 中文：渲染另一机场及一万车位布局，验证没有逐行原生控件膨胀。
     */
    private static void regionalAndScale() throws Exception {
        for(AirportLayout layout:List.of(DemoAirports.regional(),largeLayout())){
            SimulationClock clock=new SimulationClock(Instant.parse("2026-12-05T00:00:00Z"));
            var repository=new InMemoryParkingRepository(layout,clock);var devices=new SimulatedDeviceGateway();
            var service=new DemoParkingControlService(repository,new InMemorySnapshotStore(),clock,devices);
            try(var simulator=new ScenarioSimulator(service,devices,clock)){
                ControlCenterView view=new ControlCenterView(service,devices,clock,simulator);pause(view);
                try{
                    String prefix=layout.spaces().size()>1000?"large":"regional";
                    for(String module:List.of("dashboard","spaces","devices","simulation","vehicles")){
                        view.restorePresentation(UiLanguage.CHINESE,module);render(view,new Dimension(1360,850),"visual-"+prefix+"-"+module+".png");
                    }
                    if(layout.spaces().size()>1000){
                        view.restorePresentation(UiLanguage.CHINESE,"spaces");render(view,new Dimension(1360,850),"visual-large-map-scroll.png");
                        Field field=ControlCenterView.class.getDeclaredField("spaceInventory");field.setAccessible(true);
                        SpaceInventoryPanel inventory=(SpaceInventoryPanel)field.get(view);JScrollPane scroll=components(inventory,JScrollPane.class).getFirst();
                        scroll.getViewport().setViewPosition(new java.awt.Point(0,240));
                        view.restorePresentation(UiLanguage.ENGLISH,"spaces");render(view,new Dimension(1080,700),"visual-large-map-scroll-en.png");
                        inventory=(SpaceInventoryPanel)field.get(view);scroll=components(inventory,JScrollPane.class).getFirst();
                        require(scroll.getViewport().getViewPosition().y==240,"inventory scroll survives language changes");
                    }
                    require(components(view,JButton.class).size()<500,"large layouts use bounded component counts");
                    require(service.getDashboardSnapshot().totalSpaces()==layout.spaces().size(),"rendered capacity uses actual airport");
                    require(devices.queryDevices().stream().filter(d->d.kind()==mia.parking.core.port.DeviceSnapshot.Kind.SENSOR).count()==layout.spaces().size(),"equipment inventory matches actual spaces");
                }finally{view.stop();}
            }
        }
    }

    /** Generates a large fixture through explicit metadata. 中文：使用明确元数据生成大规模检查样例。 */
    private static AirportLayout largeLayout(){
        var zones=new ArrayList<AirportLayout.Zone>();var spaces=new ArrayList<AirportLayout.Space>();
        var driving=new java.util.LinkedHashMap<String,java.util.Map<String,Integer>>();var walking=new java.util.LinkedHashMap<String,java.util.Map<String,Integer>>();
        for(int z=0;z<10;z++){String zone="AREA-"+z;zones.add(new AirportLayout.Zone(zone,zone,List.of("HUB")));
            for(int i=0;i<1000;i++){String id="S"+z+"_"+i;spaces.add(new AirportLayout.Space(id,zone,"Aisle-"+(i/100),""+(i%100+1),ParkingSpaceCategory.GENERAL,false,false,i%8==0));
                driving.put(id,java.util.Map.of("IN",200,"OUT",350));walking.put(id,java.util.Map.of("HUB",100));}}
        return new AirportLayout("SCALE","Scale Check",List.of(new AirportLayout.Terminal("HUB","Hub")),zones,
                List.of(new AirportLayout.Gate("IN","Entrance",AirportLayout.GateType.ENTRY),new AirportLayout.Gate("OUT","Exit",AirportLayout.GateType.EXIT)),
                spaces,walking,driving,java.util.Map.of(),List.of());
    }

    /** Clicks every tab in both languages and checks refresh and language-switch stability.
     * 中文：在两种语言下实际点击全部导航，检查刷新及语言切换后的选中效果。
     */
    private static void pause(ControlCenterView view) {
        try { for (String name : List.of("liveTimer", "animationTimer")) {
            Field timer = ControlCenterView.class.getDeclaredField(name); timer.setAccessible(true);
            ((javax.swing.Timer) timer.get(view)).stop();
        } } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static void navigation(ControlCenterView view) throws Exception {
        List<String> order = List.of("spaces", "devices", "simulation", "vehicles", "security", "backup",
                "fees", "users", "logs", "dashboard", "backup", "vehicles");
        for (UiLanguage language : UiLanguage.values()) {
            view.restorePresentation(language, "dashboard");
            for (String id : order) {
                Field field = ControlCenterView.class.getDeclaredField("navigationButtons");
                field.setAccessible(true);
                var buttons = (java.util.Map<?, ?>) field.get(view);
                ((JButton) buttons.get(id)).doClick(0);
                assertNavigation(view, id);
                refresh(view);
                assertNavigation(view, id);
            }
            UiLanguage nextLanguage = language == UiLanguage.CHINESE ? UiLanguage.ENGLISH : UiLanguage.CHINESE;
            components(view, javax.swing.JComboBox.class).stream()
                    .filter(combo -> "header.language".equals(combo.getName())).findFirst().orElseThrow().setSelectedItem(nextLanguage);
            require(view.currentLanguage()==nextLanguage,"language dropdown changes language");
            assertNavigation(view, "vehicles");
        }
    }

    /** Requires exactly one highlighted tab matching the visible page.
     * 中文：要求唯一高亮项与当前实际显示的页面一致。
     */
    private static void assertNavigation(ControlCenterView view, String selected) throws Exception {
        require(selected.equals(view.currentModule()), "navigation opens requested module: " + selected);
        Field field = ControlCenterView.class.getDeclaredField("navigationButtons");
        field.setAccessible(true);
        var buttons = (java.util.Map<?, ?>) field.get(view);
        for (var entry : buttons.entrySet()) {
            JButton button = (JButton) entry.getValue();
            boolean active = selected.equals(entry.getKey());
            require(button.getForeground().equals(active ? UiTheme.BLUE : UiTheme.MUTED), "navigation text: " + entry.getKey());
            require(button.getBackground().equals(active ? new java.awt.Color(246, 249, 255) : UiTheme.SURFACE),
                    "navigation background: " + entry.getKey());
            var border = (javax.swing.border.MatteBorder) button.getBorder();
            require(border.getMatteColor().equals(active ? UiTheme.BLUE : UiTheme.SURFACE), "navigation underline: " + entry.getKey());
        }
        Field pagesField = ControlCenterView.class.getDeclaredField("pages");
        pagesField.setAccessible(true);
        Container pages = (Container) pagesField.get(view);
        List<String> modules = List.of("dashboard", "spaces", "devices", "simulation", "vehicles",
                "security", "backup", "fees", "users", "logs");
        for (int index = 0; index < modules.size(); index++) {
            require(pages.getComponent(index).isVisible() == selected.equals(modules.get(index)),
                    "visible page matches navigation: " + modules.get(index));
        }
    }

    /** Locates the note inside the active security page only. 中文：只在当前安全页面定位巡逻备注，排除隐藏页面。 */
    private static javax.swing.JTextArea patrolNote(ControlCenterView view) throws Exception {
        Field field = ControlCenterView.class.getDeclaredField("pages");
        field.setAccessible(true);
        Container pages = (Container) field.get(view);
        for (Component page : pages.getComponents()) {
            if (page.isVisible()) return components((Container)page,javax.swing.JTextArea.class).stream().filter(area->"patrol.note".equals(area.getName())).findFirst().orElseThrow();
        }
        throw new AssertionError("No active security page");
    }

    /** Exercises detached drafts, invalid input and applying changed structure. 中文：检查草稿隔离、无效输入与结构应用。 */
    private static void layout(AirportLayout original) throws Exception {
        AtomicReference<AirportLayout> applied = new AtomicReference<>();
        LayoutEditorPanel panel = new LayoutEditorPanel(original, UiLanguage.CHINESE, applied::set);
        List<JTable> tables = components(panel, JTable.class);
        JTable counts = tables.get(3);
        JTable attributes = tables.getLast();
        for (int row = 0; row < counts.getRowCount(); row++) counts.setValueAt(row == 0 ? 2 : 0, row, 2);
        button(panel, "按数量更新草稿").doClick();
        require(attributes.getRowCount() == 2 && applied.get() == null && original.spaces().size() == 144, "draft cannot mutate live layout");
        attributes.setValueAt(0, 0, 8);
        button(panel, "校验并应用布局").doClick();
        require(applied.get() == null, "invalid distance blocks apply");
        attributes.setValueAt(50, 0, 8);
        button(panel, "校验并应用布局").doClick();
        require(applied.get() != null && applied.get().spaces().size() == 2 && applied.get().gateDistances().get("A-X01").get("WEST") == 50,
                "changed structure and distance applied together");
        render(panel, new Dimension(1000, 640), "visual-layout-editor.png");
    }

    /** Invokes a timer tick without waiting for wall time. 中文：不等待墙上时间，直接执行一次实时刷新。 */
    private static void refresh(ControlCenterView view) throws Exception {
        Method method = ControlCenterView.class.getDeclaredMethod("refreshLivePage");
        method.setAccessible(true);
        method.invoke(view);
    }

    /** Finds a labelled action. 中文：按文案定位操作按钮。 */
    private static JButton button(Container root, String text) {
        return components(root, JButton.class).stream().filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    /** Collects editable text controls. 中文：收集所有文本输入控件。 */
    private static List<JTextField> fields(Container root) { return components(root, JTextField.class); }

    /** Recursively collects components of one type. 中文：递归收集指定类型组件。 */
    private static <T> List<T> components(Container root, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container container) result.addAll(components(container, type));
        }
        return result;
    }

    /** Lays out a peerless Swing tree. 中文：布局未创建原生窗口的 Swing 组件树。 */
    private static void layoutTree(Container container) {
        container.doLayout();
        for (Component component : container.getComponents()) if (component instanceof Container child) layoutTree(child);
    }

    /** Writes a real Swing paint result for visual review. 中文：输出真实 Swing 绘制结果供视觉检查。 */
    private static void render(JPanel panel, Dimension size, String name) throws Exception {
        panel.setSize(size);
        layoutTree(panel);
        BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        panel.printAll(graphics);
        graphics.dispose();
        Path directory = Path.of("out", "checks");
        Files.createDirectories(directory);
        ImageIO.write(image, "png", directory.resolve(name).toFile());
    }

    /** Fails a UI integration check. 中文：界面集成条件不满足时立即失败。 */
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

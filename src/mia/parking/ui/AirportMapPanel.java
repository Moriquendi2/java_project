/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import mia.parking.core.domain.*;
import mia.parking.core.domain.AirportLayout.*;
import mia.parking.core.domain.AirportLayout.Point;
import mia.parking.core.port.Clock;
import mia.parking.core.port.DeviceSnapshot;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Native reference-style airport, zone and aisle map with shared drawing/hit geometry.
 * 中文：原生机场、分区、车道三级地图，绘图与点击检测共用几何形状。
 */
final class AirportMapPanel extends JPanel {
    /** Map drill-down levels. 中文：地图逐级查看层级。 */
    enum Level { OVERVIEW, ZONE, AISLE }
    /** Presentation state survives data and language refreshes. 中文：数据刷新与语言切换时保留的展示状态。 */
    static final class State {
        Level level=Level.OVERVIEW;
        String zoneId;
        String aisle;
        int scrollX,scrollY;
    }
    /** Delegates business actions to the parent console. 中文：把业务操作交回控制台。 */
    record Actions(Consumer<String> space,Consumer<String> device,Consumer<String> terminal,Consumer<String> gate,
                   Consumer<String> manageZone,Runnable help) { }
    /** Uses the same shape for drawing and clicking. 中文：绘制和点击使用同一形状。 */
    private record Hit(Shape shape,String kind,String id,String caption) { }
    private final AirportLayout layout;
    private final UiLanguage language;
    private final Clock clock;
    private final State state;
    private final Actions actions;
    private final OverviewLayout autoOverview;
    private final JPanel toolbar=new JPanel(new BorderLayout());
    private final Canvas canvas=new Canvas();
    private final JScrollPane mapScroll;
    private final java.awt.Point pendingScroll;
    private boolean restoreScroll=true;
    private DashboardSnapshot snapshot;
    private List<ScenarioSimulator.VehicleTrip> trips=List.of();
    private Map<String,ParkingSpace> spaces=Map.of();
    private Map<String,DeviceSnapshot> devices=Map.of();
    private final Map<String,MapNode> nodes=new LinkedHashMap<>();
    private final List<Hit> hits=new ArrayList<>();
    private final Map<String,Map<String,List<Space>>> groups=new LinkedHashMap<>();
    private AffineTransform transform=new AffineTransform();
    private String hover;
    private String filterQuery="",filterStatus="all",filterFeature="all";

    /** Creates a reusable map with immutable airport data. 中文：用不可变机场资料创建可复用地图。 */
    AirportMapPanel(AirportLayout layout,UiLanguage language,Clock clock,State state,Actions actions) {
        super(new BorderLayout());
        this.layout=layout;this.language=language;this.clock=clock;this.state=state;this.actions=actions;
        autoOverview=layout.geometry().isEmpty()&&layout.roads().isEmpty()?new OverviewLayout(layout):null;
        pendingScroll=new java.awt.Point(state.scrollX,state.scrollY);
        for(Space space:layout.spaces())groups.computeIfAbsent(space.zoneId(),id->new LinkedHashMap<>())
                .computeIfAbsent(space.aisleCode(),id->new ArrayList<>()).add(space);
        setBackground(UiTheme.SURFACE);setBorder(UiTheme.cardBorder(12,14,10,14));
        buildNodes();toolbar.setOpaque(false);add(toolbar,BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(canvas);mapScroll=scroll;scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().addChangeListener(event->{if(!restoreScroll){java.awt.Point point=scroll.getViewport().getViewPosition();state.scrollX=point.x;state.scrollY=point.y;}});
        scroll.getVerticalScrollBar().setUnitIncrement(32);scroll.getHorizontalScrollBar().setUnitIncrement(32);
        add(scroll,BorderLayout.CENTER);
        JLabel hint=new JLabel(text("map.interaction.hint"));hint.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,10));
        hint.setForeground(UiTheme.MUTED);hint.setBorder(BorderFactory.createEmptyBorder(8,4,0,4));add(hint,BorderLayout.SOUTH);
        setPreferredSize(new Dimension(1100,610));setMaximumSize(new Dimension(Integer.MAX_VALUE,610));
        setAlignmentX(LEFT_ALIGNMENT);rebuildToolbar();
    }

    /** Restores native scroll position after the new viewport receives its dimensions.
     * 中文：新视口取得尺寸后恢复原生滚动位置。
     */
    @Override public void doLayout(){
        super.doLayout();
        if(restoreScroll&&mapScroll.getWidth()>0&&mapScroll.getHeight()>0){
            mapScroll.doLayout();mapScroll.getViewport().doLayout();mapScroll.getViewport().setViewPosition(pendingScroll);restoreScroll=false;
            java.awt.Point actual=mapScroll.getViewport().getViewPosition();state.scrollX=actual.x;state.scrollY=actual.y;
        }
    }

    /** Updates only live state; geometry, selection and viewport remain intact. 中文：仅更新运行状态，保留几何、选择和视口。 */
    void update(DashboardSnapshot snapshot,List<ScenarioSimulator.VehicleTrip> trips,List<DeviceSnapshot> devices) {
        this.snapshot=snapshot;this.trips=List.copyOf(trips);
        this.spaces=snapshot.spaces().stream().collect(java.util.stream.Collectors.toMap(ParkingSpace::id,s->s));
        this.devices=devices.stream().collect(java.util.stream.Collectors.toMap(DeviceSnapshot::id,d->d));
        canvas.repaint();
    }
    /** Applies view-only space filtering. 中文：应用仅影响展示的车位筛选。 */
    void setFilter(String query,String status,String feature){filterQuery=query.trim().toLowerCase(java.util.Locale.ROOT);filterStatus=status;filterFeature=feature;canvas.repaint();}
    /** Tests filters without mutating occupancy. 中文：筛选不改变占用状态。 */
    private boolean matches(ParkingSpace space){return (filterQuery.isEmpty()||(space.id()+" "+space.assignedPlate()).toLowerCase(java.util.Locale.ROOT).contains(filterQuery))
            &&(filterStatus.equals("all")||space.status().name().equals(filterStatus))
            &&(filterFeature.equals("all")||filterFeature.equals("accessible")&&space.accessible()||filterFeature.equals("charging")&&space.charging());}

    /** Repaints visual animation without querying business data. 中文：仅重绘视觉动画，不查询业务数据。 */
    void animate(){canvas.repaint();}
    /** Navigates to one configured zone. 中文：定位一个已配置分区。 */
    void showZone(String id){if(layout.zones().stream().anyMatch(z->z.id().equals(id))){state.zoneId=id;state.level=Level.ZONE;resetViewport();}}
    /** Opens a configured aisle. 中文：进入已配置车道。 */
    void showAisle(String zone,String aisle){state.zoneId=zone;state.aisle=aisle;state.level=Level.AISLE;resetViewport();}
    /** Returns to overview. 中文：返回机场全景。 */
    void showOverview(){state.level=Level.OVERVIEW;resetViewport();}
    /** Resets viewport only after deliberate navigation. 中文：仅在用户主动导航后重置视口。 */
    private void resetViewport(){restoreScroll=false;state.scrollX=0;state.scrollY=0;mapScroll.getViewport().setViewPosition(new java.awt.Point());rebuildToolbar();canvas.revalidate();canvas.repaint();}

    /** Builds a stable auto layout, reserving explicitly positioned areas. 中文：自动排布时为显式位置预留区域。 */
    private void buildNodes(){
        layout.geometry().forEach((key,node)->{
            if(node.outline().isEmpty()&&!key.startsWith("gate:"))nodes.put(key,rectangle(node.label().x(),node.label().y(),.18,key.startsWith("zone:")?.16:.12));
            else nodes.put(key,node);
        });
        place("terminal",layout.terminals().stream().map(Terminal::id).toList(),.075,.38,.18,.12);
        place("zone",layout.zones().stream().map(Zone::id).toList(),.43,.71,.18,.16);
        place("gate",layout.gates().stream().map(Gate::id).toList(),.83,.94,.055,.065);
    }
    /** Finds non-overlapping cells for missing presentation data. 中文：为缺省展示资料寻找不重叠单元。 */
    private void place(String kind,List<String> ids,double top,double bottom,double preferredWidth,double preferredHeight){
        int columns=Math.max(1,Math.min(ids.size(),(int)Math.ceil(Math.sqrt(ids.size()*2.0))));
        int rows=Math.max(1,(int)Math.ceil(ids.size()/(double)columns));
        double width=Math.min(preferredWidth,.88/columns*.84),height=Math.min(preferredHeight,(bottom-top)/rows*.8);
        for(int index=0;index<ids.size();index++){
            String key=kind+":"+ids.get(index);if(nodes.containsKey(key))continue;
            MapNode node=null;
            for(int attempt=0;attempt<Math.max(1,ids.size()*3);attempt++){
                int cell=(index+attempt)%(columns*rows);
                int rowCount=Math.min(columns,Math.max(1,ids.size()-(cell/columns)*columns));
                double x=.5+((cell%columns)-(rowCount-1)/2.0)*.88/columns,y=top+(cell/columns+.5)*(bottom-top)/rows;
                MapNode candidate=rectangle(x,y,width,height);
                Rectangle2D area=worldShape(candidate).getBounds2D();
                boolean overlaps=nodes.entrySet().stream().filter(e->e.getKey().startsWith(kind+":"))
                        .anyMatch(e->worldShape(e.getValue()).getBounds2D().intersects(area));
                if(!overlaps||attempt==Math.max(1,ids.size()*3)-1){node=candidate;break;}
            }
            nodes.put(key,node);
        }
    }
    /** Constructs an automatically placed rectangular node. 中文：构造自动排列的矩形节点。 */
    private MapNode rectangle(double x,double y,double width,double height){
        return new MapNode(List.of(boundedPoint(x-width/2,y-height/2),boundedPoint(x+width/2,y-height/2),
                boundedPoint(x+width/2,y+height/2),boundedPoint(x-width/2,y+height/2)),new Point(x,y));
    }
    /** Keeps optional node outlines inside the display canvas. 中文：让可选节点轮廓保持在显示画布内。 */
    private Point boundedPoint(double x,double y){return new Point(Math.max(0,Math.min(1,x)),Math.max(0,Math.min(1,y)));}

    /** Converts normalized contours into reference-canvas geometry. 中文：把标准化轮廓转换为参考画布几何。 */
    private Shape worldShape(MapNode node){
        if(node.outline().isEmpty())return new Ellipse2D.Double(node.label().x()*1200-23,node.label().y()*650-23,46,46);
        Path2D path=new Path2D.Double();boolean first=true;
        for(Point point:node.outline()){if(first){path.moveTo(point.x()*1200,point.y()*650);first=false;}else path.lineTo(point.x()*1200,point.y()*650);}
        path.closePath();return path;
    }
    /** Creates breadcrumbs and map controls. 中文：创建面包屑和地图操作控件。 */
    private void rebuildToolbar(){
        toolbar.removeAll();JPanel crumbs=new JPanel(new FlowLayout(FlowLayout.LEFT,5,3));crumbs.setOpaque(false);
        JButton home=new UiButton(text("map.overview"));home.addActionListener(e->showOverview());crumbs.add(home);
        if(state.level!=Level.OVERVIEW){JButton zone=new UiButton(zoneName(state.zoneId));zone.addActionListener(e->showZone(state.zoneId));crumbs.add(new JLabel("/"));crumbs.add(zone);}
        if(state.level==Level.AISLE){crumbs.add(new JLabel("/"));crumbs.add(new JLabel(state.aisle));}
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,3));tools.setOpaque(false);
        if(state.level==Level.OVERVIEW){
            JButton focus=new UiButton(text("map.focusZone"));focus.setIcon(new UiIcon("zoom",15));focus.setEnabled(!layout.zones().isEmpty());
            focus.addActionListener(e->{String id=layout.zones().stream().filter(z->z.id().equals(state.zoneId)).map(Zone::id).findFirst()
                    .orElseGet(()->layout.zones().stream().filter(z->!groups.getOrDefault(z.id(),Map.of()).isEmpty()).findFirst()
                            .orElse(layout.zones().getFirst()).id());showZone(id);});tools.add(focus);
        }else{
            JButton back=new UiButton(text("map.returnOverview"));back.setIcon(new UiIcon("home",15));back.addActionListener(e->showOverview());tools.add(back);
            JButton manage=new UiButton(text("map.manageZone"));manage.setIcon(new UiIcon("spaces",15));manage.addActionListener(e->actions.manageZone().accept(state.zoneId));tools.add(manage);
        }
        JButton help=new UiButton("");help.setIcon(new UiIcon("help",16));help.setToolTipText(text("map.help"));
        help.getAccessibleContext().setAccessibleName(text("map.help"));help.addActionListener(e->actions.help().run());tools.add(help);
        toolbar.add(crumbs,BorderLayout.CENTER);toolbar.add(tools,BorderLayout.EAST);toolbar.revalidate();toolbar.repaint();
    }
    /** Returns configured zone names unchanged. 中文：原样读取配置的分区名称。 */
    private String zoneName(String id){return layout.zones().stream().filter(z->z.id().equals(id)).map(Zone::name).findFirst().orElse("—");}
    /** Reads localized UI text. 中文：读取本地化界面文案。 */
    private String text(String key){return UiText.text(language,key);}
    /** Lists explicit aisle definitions in data order. 中文：按资料顺序列出明确车道。 */
    private List<String> aisles(String zone){return List.copyOf(groups.getOrDefault(zone,Map.of()).keySet());}
    /** Returns current zone metrics. 中文：读取当前分区指标。 */
    private ZoneSnapshot zoneStats(String id){return snapshot==null?new ZoneSnapshot(id,0,0):snapshot.zones().stream().filter(z->z.zoneId().equals(id)).findFirst().orElse(new ZoneSnapshot(id,0,0));}
    /** Draws centred labels using configured business values. 中文：居中绘制配置的业务值。 */
    private void centered(Graphics2D g,String value,double x,double y,int size,Color color,boolean bold){
        g.setFont(new Font(UiTheme.FONT_FAMILY,bold?Font.BOLD:Font.PLAIN,size));g.setColor(color);
        g.drawString(value,(float)(x-g.getFontMetrics().stringWidth(value)/2.0),(float)y);
    }
    /** Reads operational colour without changing domain state. 中文：读取运行状态颜色，不改变领域状态。 */
    private Color statusColor(ParkingSpaceStatus status){return switch(status){
        case FREE->new Color(230,234,240);case RESERVED->new Color(182,239,215);case OCCUPIED->new Color(162,227,199);
        case MISPARKED->new Color(249,185,193);case OVERDUE->new Color(248,210,155);case DISABLED->new Color(79,94,112);};}

    /** Draws and operates the three map levels using one world transform. 中文：用统一世界坐标绘制和操作三级地图。 */
    private final class Canvas extends JPanel implements Scrollable {
        /** Installs hover and drill-down actions; wheel scrolling belongs to the viewport.
         * 中文：安装悬停和逐级点击操作；滚轮由普通滚动视口处理。
         */
        private Canvas(){
            setBackground(new Color(247,250,254));setFocusable(true);setToolTipText("");
            getAccessibleContext().setAccessibleName(text("map.preview"));
            MouseAdapter mouse=new MouseAdapter(){
                /** Dispatches the foremost visible hit region. 中文：分派最上层可见命中区域。 */
                @Override public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)){Hit hit=hit(e.getPoint());if(hit!=null)activate(hit);}}
                /** Updates hover feedback only. 中文：仅更新悬停反馈。 */
                @Override public void mouseMoved(MouseEvent e){Hit hit=hit(e.getPoint());String next=hit==null?null:hit.kind()+hit.id();
                    if(!java.util.Objects.equals(hover,next)){hover=next;setCursor(hit==null?Cursor.getDefaultCursor():Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));repaint();}}
                /** Clears relation highlighting on exit. 中文：鼠标离开地图后清除关联高亮。 */
                @Override public void mouseExited(MouseEvent e){hover=null;setCursor(Cursor.getDefaultCursor());repaint();}
            };
            addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        /** Resolves tooltip text through the drawing transform. 中文：通过绘图变换解析提示内容。 */
        @Override public String getToolTipText(MouseEvent event){Hit hit=hit(event.getPoint());return hit==null?null:hit.caption();}
        /** Reserves scrolling height for the actual aisle count. 中文：按实际车道数量预留滚动高度。 */
        @Override public Dimension getPreferredSize(){
            int width=getParent()==null?1000:Math.max(1,getParent().getWidth());
            int height=getParent()==null||getParent().getHeight()<=0?540:getParent().getHeight();
            if(state.level==Level.OVERVIEW)return new Dimension(width,height);
            double scale=Math.min(width/1200.0,height/650.0);
            return new Dimension(width,Math.max(height,(int)Math.ceil(worldHeight()*scale)));
        }
        /** Draws only shapes intersecting the visible graphics clip. 中文：仅绘制与可见裁剪区域相交的车位。 */
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(224,233,244));for(int x=0;x<getWidth();x+=31)g.drawLine(x,0,x,getHeight());
            for(int y=0;y<getHeight();y+=31)g.drawLine(0,y,getWidth(),y);
            int viewportHeight=getParent()==null?540:Math.max(1,getParent().getHeight());
            double worldWidth=state.level==Level.OVERVIEW&&autoOverview!=null?autoOverview.width:1200;
            double referenceHeight=state.level==Level.OVERVIEW&&autoOverview!=null?autoOverview.height:650;
            double scale=Math.min(getWidth()/worldWidth,viewportHeight/referenceHeight);
            double vertical=state.level==Level.OVERVIEW||worldHeight()<=650?(viewportHeight-referenceHeight*scale)/2:0;
            transform=new AffineTransform();transform.translate((getWidth()-worldWidth*scale)/2,vertical);transform.scale(scale,scale);
            g.transform(transform);hits.clear();
            if(state.level==Level.OVERVIEW)overview(g);else if(state.level==Level.ZONE)zone(g);else aisle(g);
            movingCars(g);g.dispose();
        }
        /** Uses native viewport width and vertical scrolling. 中文：跟随原生视口宽度并支持纵向滚动。 */
        @Override public boolean getScrollableTracksViewportWidth(){return true;}
        /** Preserves content height. 中文：保留内容高度。 */
        @Override public boolean getScrollableTracksViewportHeight(){return state.level==Level.OVERVIEW;}
        /** Supplies the native preferred viewport size. 中文：提供原生视口首选尺寸。 */
        @Override public Dimension getPreferredScrollableViewportSize(){return new Dimension(1000,540);}
        /** Supplies small scroll steps. 中文：提供小步滚动距离。 */
        @Override public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 28;}
        /** Supplies page scroll steps. 中文：提供整页滚动距离。 */
        @Override public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(28,r.height-28);}
    }
    /** Computes reference-space height without creating per-space components. 中文：不创建逐车位组件，计算参考画布高度。 */
    private double worldHeight(){
        if(state.level==Level.OVERVIEW)return 650;
        if(state.level==Level.AISLE){long count=groups.getOrDefault(state.zoneId,Map.of()).getOrDefault(state.aisle,List.of()).size();
            return Math.max(650,250+Math.ceil(count/6.0)*140+110);}
        int rows=0;for(String aisle:aisles(state.zoneId)){long count=groups.getOrDefault(state.zoneId,Map.of()).getOrDefault(aisle,List.of()).size();rows+=(int)Math.ceil(count/12.0);}
        return Math.max(650,190+rows*100);
    }
    /** Inverts the exact current painting transform for hit testing. 中文：使用当前绘图变换的逆变换命中检测。 */
    private Hit hit(java.awt.Point screen){
        try{Point2D point=transform.inverseTransform(screen,null);for(int i=hits.size()-1;i>=0;i--){Hit hit=hits.get(i);if(hit.shape().contains(point))return hit;}}
        catch(NoninvertibleTransformException ignored){return null;}return null;
    }
    /** Performs navigation or delegates one business action. 中文：执行导航或委托业务操作。 */
    private void activate(Hit hit){switch(hit.kind()){
        case "zone"->showZone(hit.id());case "aisle"->showAisle(state.zoneId,hit.id());case "space"->actions.space().accept(hit.id());
        case "terminal"->actions.terminal().accept(hit.id());case "gate"->actions.gate().accept(hit.id());case "device"->actions.device().accept(hit.id());default->{} }}

    /** Draws configured airport nodes, roads and device markers. 中文：绘制配置的机场节点、道路和设备标记。 */
    private void overview(Graphics2D g){
        if(autoOverview!=null){automaticOverview(g);return;}
        centered(g,layout.name()+" · "+text("map.overview"),600,30,13,UiTheme.MUTED,true);
        Color[] fills={new Color(255,244,197),new Color(251,215,200),new Color(222,223,241),new Color(219,233,201),new Color(215,220,228),new Color(255,197,143)};
        for(int i=0;i<layout.terminals().size();i++){
            Terminal terminal=layout.terminals().get(i);MapNode node=nodes.get("terminal:"+terminal.id());Shape shape=worldShape(node);
            g.setColor(fills[i%fills.length]);g.fill(shape);g.setColor(new Color(139,170,205));g.setStroke(new BasicStroke(1.6f));g.draw(shape);
            double x=node.label().x()*1200,y=node.label().y()*650;
            centered(g,terminal.name(),x,y-3,17,UiTheme.INK,true);centered(g,terminal.id(),x,y+15,10,UiTheme.MUTED,false);
            plane(g,x,y-55);hits.add(new Hit(shape,"terminal",terminal.id(),terminal.name()));
        }
        for(Zone zone:layout.zones()){
            MapNode node=nodes.get("zone:"+zone.id());Shape shape=worldShape(node);ZoneSnapshot stats=zoneStats(zone.id());
            g.setPaint(new GradientPaint(0,(float)shape.getBounds2D().getMinY(),Color.WHITE,0,(float)shape.getBounds2D().getMaxY(),new Color(233,242,252)));
            g.fill(shape);g.setColor(new Color(130,171,213));g.setStroke(new BasicStroke(1.8f));g.draw(shape);
            double x=node.label().x()*1200,y=node.label().y()*650;
            centered(g,zone.name(),x,y-3,15,new Color(65,102,143),true);
            centered(g,stats.occupiedSpaces()+" / "+stats.totalSpaces()+" · "+stats.occupancyPercent()+"%",x,y+20,11,UiTheme.MUTED,false);
            g.setColor(new Color(217,230,243));g.fillRoundRect((int)x-45,(int)y+31,90,5,3,3);
            g.setColor(stats.occupancyPercent()>=90?UiTheme.RED:stats.occupancyPercent()>=80?UiTheme.AMBER:UiTheme.GREEN);
            g.fillRoundRect((int)x-45,(int)y+31,90*stats.occupancyPercent()/100,5,3,3);
            hits.add(new Hit(shape,"zone",zone.id(),zone.name()+" · "+stats.occupiedSpaces()+"/"+stats.totalSpaces()));
        }
        List<List<Point>> roads=layout.roads().isEmpty()?automaticRoads():layout.roads();
        for(List<Point> points:roads)drawRoad(g,points);
        for(Zone zone:layout.zones()){
            MapNode node=nodes.get("zone:"+zone.id());Rectangle2D bounds=worldShape(node).getBounds2D();
            double x=bounds.getCenterX(),labelY=node.label().y()*650;
            double contentBottom=labelY+36;
            double y=Math.max(bounds.getMaxY()-15,contentBottom+8+20);
            g.setColor(UiTheme.BLUE);g.fillRoundRect((int)x-18,(int)y-20,36,40,6,6);centered(g,"P",x,y+9,28,Color.WHITE,true);
            hits.add(new Hit(new Rectangle2D.Double(x-22,y-24,44,48),"zone",zone.id(),zone.name()));
            var first=layout.spaces().stream().filter(space->space.zoneId().equals(zone.id())).findFirst();
            if(first.isPresent()){devicePin(g,x+42,y+40,"CAM-"+first.get().id(),false);devicePin(g,x-42,y+40,"SNR-"+first.get().id(),true);}
        }
        for(Gate gate:layout.gates()){
            MapNode node=nodes.get("gate:"+gate.id());double x=node.label().x()*1200,y=node.label().y()*650;
            DeviceSnapshot device=devices.get("BAR-"+gate.id());drawGate(g,x,y,device!=null&&device.open());
            centered(g,gate.name(),x,y+46,11,UiTheme.INK,true);hits.add(new Hit(new Ellipse2D.Double(x-24,y-24,48,48),"gate",gate.id(),gate.name()));
            devicePin(g,x-36,y-35,"CAM-GATE-"+gate.id(),false);
        }
    }
    /** Paints the SQL/XML topology from reserved geometry, with connections behind all card content.
     * 中文：按预留几何绘制 SQL/XML 拓扑，连线位于全部卡片内容后方。
     */
    private void automaticOverview(Graphics2D g){
        g.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,13));
        centered(g,OverviewLayout.ellipsis(layout.name()+" · "+text("map.overview"),g.getFontMetrics(),
                (int)autoOverview.width-80),autoOverview.width/2,28,13,UiTheme.MUTED,true);
        for(var connection:autoOverview.connections)drawConnection(g,connection,false);
        for(var connection:autoOverview.connections)
            if(("zone"+connection.zoneId()).equals(hover)||("terminal"+connection.terminalId()).equals(hover))
                drawConnection(g,connection,true);
        // Paint all road casings, then surfaces, then dashes so junctions remain continuous.
        // 中文：依次绘制全部路沿、路面及虚线，保持交叉路口连续。
        for(int layer=0;layer<3;layer++)for(List<Point2D> road:autoOverview.roads)paintRoad(g,polyline(road),layer);
        Color[] fills={new Color(255,244,197),new Color(251,215,200),new Color(222,223,241),new Color(219,233,201),new Color(215,220,228),new Color(255,197,143)};
        int index=0;
        for(var terminal:autoOverview.terminals.values()){
            Rectangle2D b=terminal.bounds();
            Shape card=new RoundRectangle2D.Double(b.getX(),b.getY(),b.getWidth(),b.getHeight(),10,10);
            g.setColor(fills[index++%fills.length]);g.fill(card);g.setColor(new Color(139,170,205));g.setStroke(new BasicStroke(1.6f));g.draw(card);
            nameLines(g,terminal.terminal().name(),new Rectangle2D.Double(b.getX()+12,b.getY()+10,b.getWidth()-24,42),16,UiTheme.INK);
            g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,10));
            centered(g,OverviewLayout.ellipsis(terminal.terminal().id(),g.getFontMetrics(),130),b.getCenterX(),b.getMaxY()-12,10,UiTheme.MUTED,false);
            plane(g,b.getCenterX(),52);
            hits.add(new Hit(card,"terminal",terminal.terminal().id(),terminal.terminal().name()+" · "+terminal.terminal().id()));
        }
        for(var zone:autoOverview.zones.values()){
            Rectangle2D b=zone.bounds();ZoneSnapshot stats=zoneStats(zone.zone().id());
            Shape card=new RoundRectangle2D.Double(b.getX(),b.getY(),b.getWidth(),b.getHeight(),12,12);
            g.setPaint(new GradientPaint(0,(float)b.getMinY(),Color.WHITE,0,(float)b.getMaxY(),new Color(233,242,252)));
            g.fill(card);g.setColor(new Color(130,171,213));g.setStroke(new BasicStroke(1.8f));g.draw(card);
            Rectangle2D badge=zone.badge();g.setColor(UiTheme.BLUE);
            g.fillRoundRect((int)badge.getX(),(int)badge.getY(),(int)badge.getWidth(),(int)badge.getHeight(),6,6);
            g.setColor(Color.WHITE);g.setStroke(new BasicStroke(3));
            g.draw(new RoundRectangle2D.Double(badge.getX(),badge.getY(),badge.getWidth(),badge.getHeight(),6,6));
            centered(g,"P",badge.getCenterX(),badge.getY()+30,28,Color.WHITE,true);
            nameLines(g,zone.zone().name(),zone.name(),16,new Color(65,102,143));
            Rectangle2D metrics=zone.metrics();
            String usage=stats.occupiedSpaces()+" / "+stats.totalSpaces()+" · "+stats.occupancyPercent()+"%";
            g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,12));
            centered(g,OverviewLayout.ellipsis(usage,g.getFontMetrics(),(int)metrics.getWidth()),metrics.getCenterX(),metrics.getY()+15,12,UiTheme.MUTED,false);
            Rectangle2D bar=zone.progress();g.setColor(new Color(217,230,243));g.fill(new RoundRectangle2D.Double(bar.getX(),bar.getY(),bar.getWidth(),bar.getHeight(),6,6));
            g.setColor(stats.occupancyPercent()>=90?UiTheme.RED:stats.occupancyPercent()>=80?UiTheme.AMBER:UiTheme.GREEN);
            g.fill(new RoundRectangle2D.Double(bar.getX(),bar.getY(),bar.getWidth()*Math.min(100,Math.max(0,stats.occupancyPercent()))/100,bar.getHeight(),6,6));
            hits.add(new Hit(card,"zone",zone.zone().id(),zone.zone().name()+" · "+usage));
            hits.add(new Hit(badge,"zone",zone.zone().id(),zone.zone().name()+" · "+usage));
            if(zone.spaceId()!=null){devicePin(g,zone.sensor().x,zone.sensor().y,"SNR-"+zone.spaceId(),true);
                devicePin(g,zone.camera().x,zone.camera().y,"CAM-"+zone.spaceId(),false);}
        }
        for(var gate:autoOverview.gates.values()){
            double x=gate.center().x,y=gate.center().y;DeviceSnapshot device=devices.get("BAR-"+gate.gate().id());
            drawGate(g,x,y,device!=null&&device.open());
            nameLines(g,gate.gate().name(),gate.name(),12,UiTheme.INK);
            String direction=text("gate.type."+gate.gate().type().name().toLowerCase(java.util.Locale.ROOT));
            centered(g,direction,x,y+87,11,UiTheme.MUTED,false);
            String caption=gate.gate().name()+" · "+direction;
            hits.add(new Hit(new Ellipse2D.Double(x-24,y-24,48,48),"gate",gate.gate().id(),caption));
            hits.add(new Hit(gate.name(),"gate",gate.gate().id(),caption));
            devicePin(g,gate.camera().x,gate.camera().y,"CAM-GATE-"+gate.gate().id(),false);
        }
    }

    /** Paints measured names inside independent one/two-line content regions.
     * 中文：把实测的一行或两行名称绘制在独立内容区域内。
     */
    private void nameLines(Graphics2D g,String name,Rectangle2D area,int size,Color color){
        g.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,size));FontMetrics metrics=g.getFontMetrics();
        List<String> lines=OverviewLayout.lines(name,metrics,(int)area.getWidth());
        double lineHeight=metrics.getHeight(),top=area.getCenterY()-lines.size()*lineHeight/2;
        for(int i=0;i<lines.size();i++)centered(g,lines.get(i),area.getCenterX(),top+metrics.getAscent()+i*lineHeight,size,color,true);
    }

    /** Draws a subtle relation, with a halo to distinguish crossings and a final hover overlay.
     * 中文：用浅色连接线和交叉处描边区分服务关系，悬停高亮最后覆盖。
     */
    private void drawConnection(Graphics2D g,OverviewLayout.Connection connection,boolean highlighted){
        Shape path=polyline(connection.points());g.setStroke(new BasicStroke(highlighted?6:4,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setColor(new Color(247,250,254));g.draw(path);
        g.setStroke(new BasicStroke(highlighted?2.5f:1.4f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setColor(highlighted?UiTheme.BLUE:new Color(174,195,217));g.draw(path);
    }

    /** Builds pixel-space polylines shared by roads and connections. 中文：构造道路与关联线使用的像素空间折线。 */
    private Shape polyline(List<Point2D> points){
        Path2D path=new Path2D.Double();if(points.isEmpty())return path;
        path.moveTo(points.getFirst().getX(),points.getFirst().getY());
        for(Point2D point:points.subList(1,points.size()))path.lineTo(point.getX(),point.getY());return path;
    }

    /** Paints one road layer, preserving the shared-clock traffic animation.
     * 中文：绘制单层道路，保留由共享时钟驱动的交通虚线动画。
     */
    private void paintRoad(Graphics2D g,Shape path,int layer){
        if(layer<2){g.setStroke(new BasicStroke(layer==0?40:30,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.setColor(layer==0?new Color(180,204,226):new Color(126,166,203));}
        else{float phase=(float)(Math.floorMod(clock.now().toEpochMilli(),20000)/400.0);
            g.setStroke(new BasicStroke(2,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND,1,new float[]{14,12},phase));g.setColor(Color.WHITE);}
        g.draw(path);
    }

    /** Connects automatically placed nodes with a readable access-road schematic. 中文：连接自动排列节点，生成清晰的出入道路示意。 */
    private List<List<Point>> automaticRoads(){
        List<List<Point>> roads=new ArrayList<>();roads.add(List.of(new Point(.07,.79),new Point(.93,.79)));
        for(Zone zone:layout.zones()){
            Rectangle2D bounds=worldShape(nodes.get("zone:"+zone.id())).getBounds2D();
            roads.add(List.of(new Point(bounds.getCenterX()/1200,Math.min(.78,bounds.getMaxY()/650)),new Point(bounds.getCenterX()/1200,.79)));
        }
        for(Gate gate:layout.gates()) {Point point=nodes.get("gate:"+gate.id()).label();roads.add(List.of(point,new Point(point.x(),.79)));}
        return roads;
    }
    /** Paints a reference-style road with traffic dashes. 中文：绘制参考样式道路及交通虚线。 */
    private void drawRoad(Graphics2D g,List<Point> points){
        if(points.size()<2)return;Path2D path=new Path2D.Double();path.moveTo(points.getFirst().x()*1200,points.getFirst().y()*650);
        for(Point p:points.subList(1,points.size()))path.lineTo(p.x()*1200,p.y()*650);
        g.setStroke(new BasicStroke(40,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.setColor(new Color(180,204,226));g.draw(path);
        g.setStroke(new BasicStroke(30,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.setColor(new Color(126,166,203));g.draw(path);
        float phase=(float)(Math.floorMod(clock.now().toEpochMilli(),20000)/400.0);
        g.setStroke(new BasicStroke(2,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND,1,new float[]{14,12},phase));g.setColor(Color.WHITE);g.draw(path);
    }
    /** Paints a small aircraft silhouette. 中文：绘制小型飞机轮廓。 */
    private void plane(Graphics2D g,double x,double y){
        Path2D p=new Path2D.Double();double[] xy={0,-16,3,-4,13,3,13,6,3,4,3,11,7,14,7,16,0,14,-7,16,-7,14,-3,11,-3,4,-13,6,-13,3,-3,-4};
        p.moveTo(x+xy[0],y+xy[1]);for(int i=2;i<xy.length;i+=2)p.lineTo(x+xy[i],y+xy[i+1]);p.closePath();g.setColor(new Color(151,171,199));g.fill(p);
    }
    /** Paints a barrier and its open state. 中文：绘制闸杆及开启状态。 */
    private void drawGate(Graphics2D g,double x,double y,boolean open){
        g.setColor(Color.WHITE);g.fill(new Ellipse2D.Double(x-18,y-18,36,36));g.setColor(new Color(147,174,201));g.setStroke(new BasicStroke(1.5f));g.draw(new Ellipse2D.Double(x-18,y-18,36,36));
        g.setColor(new Color(94,121,146));g.fillRoundRect((int)x-12,(int)y-8,9,16,2,2);g.setColor(open?UiTheme.GREEN:UiTheme.AMBER);g.fillRect((int)x-10,(int)y-5,4,4);
        Graphics2D arm=(Graphics2D)g.create();arm.translate(x-3,y-4);if(open)arm.rotate(-Math.PI/3);
        arm.setStroke(new BasicStroke(6,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));arm.setColor(new Color(238,239,242));arm.drawLine(0,0,31,0);
        arm.setStroke(new BasicStroke(4));arm.setColor(new Color(236,111,116));arm.drawLine(5,0,10,0);arm.drawLine(18,0,23,0);arm.dispose();
    }
    /** Draws zone rows using actual aisle and space counts. 中文：根据真实车道和数量绘制分区。 */
    private void zone(Graphics2D g){
        centered(g,zoneName(state.zoneId),600,72,27,new Color(45,93,148),true);
        ZoneSnapshot stats=zoneStats(state.zoneId);centered(g,stats.occupiedSpaces()+" / "+stats.totalSpaces()+" · "+stats.occupancyPercent()+"%",600,108,12,UiTheme.MUTED,false);
        int row=0;
        for(String aisle:aisles(state.zoneId)){
            List<Space> definitions=groups.getOrDefault(state.zoneId,Map.of()).getOrDefault(aisle,List.of());
            for(int start=0;start<definitions.size();start+=12){int y=157+row++*100;
                Shape band=new RoundRectangle2D.Double(140,y-5,995,92,9,9);g.setColor(new Color(246,249,253));g.fill(band);
                g.setColor(new Color(225,234,244));g.setStroke(new BasicStroke(1));g.draw(band);
                Shape label=new RoundRectangle2D.Double(45,y+8,90,68,9,9);g.setColor(new Color(234,242,252));g.fill(label);
                centered(g,aisle,90,y+37,12,UiTheme.BLUE,true);centered(g,""+definitions.size(),90,y+57,10,UiTheme.MUTED,false);
                hits.add(new Hit(label,"aisle",aisle,aisle));
                for(int n=start;n<Math.min(start+12,definitions.size());n++)space(g,definitions.get(n),159+(n-start)*80,y+5,71,76);
            }
        }
        if(row==0)centered(g,text("map.noSpaces"),600,230,14,UiTheme.MUTED,false);
    }
    /** Draws an aisle with a central access road and readable rows. 中文：绘制带中央通道的可读车道视图。 */
    private void aisle(Graphics2D g){
        List<Space> definitions=groups.getOrDefault(state.zoneId,Map.of()).getOrDefault(state.aisle,List.of());
        centered(g,zoneName(state.zoneId)+" / "+state.aisle,600,82,25,UiTheme.BLUE,true);
        centered(g,text("map.aisle.count").formatted(definitions.size()),600,116,12,UiTheme.MUTED,false);
        int columns=Math.min(6,Math.max(1,(definitions.size()+1)/2)),rows=(int)Math.ceil(definitions.size()/(double)columns),half=(rows+1)/2;
        int roadY=153+half*140+12;
        g.setColor(new Color(126,166,203));g.fillRoundRect(80,roadY,1040,75,19,19);g.setColor(Color.WHITE);g.setStroke(new BasicStroke(2,0,0,1,new float[]{17,13},0));g.drawLine(100,roadY+37,1100,roadY+37);
        int left=(1200-(columns*153+(columns-1)*19))/2;
        for(int i=0;i<definitions.size();i++){int row=i/columns;space(g,definitions.get(i),left+(i%columns)*172,153+row*140+(row>=half?109:0),153,130);}
        if(definitions.isEmpty())centered(g,text("map.noSpaces"),600,220,14,UiTheme.MUTED,false);
    }
    /** Draws only visible spaces, with independent camera and sensor hit areas. 中文：仅绘制可见车位，摄像头与传感器独立命中。 */
    private void space(Graphics2D g,Space definition,int x,int y,int width,int height){
        if(g.getClip()!=null&&!g.getClip().intersects(x-2,y-2,width+4,height+4))return;
        ParkingSpace state=spaces.get(definition.id());if(state==null)state=definition.initialState();
        boolean matching=matches(state);Composite previous=g.getComposite();if(!matching)g.setComposite(AlphaComposite.SrcOver.derive(.23f));
        int firstHit=hits.size();
        Shape tile=new RoundRectangle2D.Double(x,y,width,height,6,6);Color color=statusColor(state.status());
        if(state.status()==ParkingSpaceStatus.RESERVED&&System.currentTimeMillis()/500%2==0)color=new Color(220,249,235);
        g.setColor(color);g.fill(tile);g.setColor(new Color(180,198,217));g.setStroke(new BasicStroke(1.4f));g.draw(tile);
        boolean disabled=state.status()==ParkingSpaceStatus.DISABLED;
        centered(g,definition.id(),x+width/2.0,y+17,width<100?9:11,disabled?Color.WHITE:UiTheme.INK,true);
        if(state.status()==ParkingSpaceStatus.OCCUPIED||state.status()==ParkingSpaceStatus.MISPARKED||state.status()==ParkingSpaceStatus.OVERDUE)
            car(g,x+width/2.0,y+height*.58,width<100?.72:1.15,state.status()==ParkingSpaceStatus.MISPARKED?UiTheme.RED:state.status()==ParkingSpaceStatus.OVERDUE?UiTheme.AMBER:UiTheme.BLUE,0);
        else if(disabled){g.setColor(Color.WHITE);g.setStroke(new BasicStroke(2));g.drawLine(x+width/2-7,y+height/2-7,x+width/2+7,y+height/2+7);g.drawLine(x+width/2-7,y+height/2+7,x+width/2+7,y+height/2-7);}
        else if(state.status()==ParkingSpaceStatus.RESERVED){g.setColor(UiTheme.GREEN);g.setStroke(new BasicStroke(2));g.drawLine(x+width/2,y+height/2-9,x+width/2,y+height/2+6);g.drawLine(x+width/2-5,y+height/2+1,x+width/2,y+height/2+6);g.drawLine(x+width/2+5,y+height/2+1,x+width/2,y+height/2+6);}
        String caption=definition.id()+" · "+text("status."+state.status().name().toLowerCase(java.util.Locale.ROOT))+(state.assignedPlate()==null?"":" · "+state.assignedPlate());
        hits.add(new Hit(tile,"space",definition.id(),caption));
        if(definition.charging()){g.setColor(UiTheme.BLUE);g.setStroke(new BasicStroke(1.8f));Path2D bolt=new Path2D.Double();bolt.moveTo(x+width-9,y+height-32);bolt.lineTo(x+width-16,y+height-22);bolt.lineTo(x+width-10,y+height-22);bolt.lineTo(x+width-17,y+height-12);g.draw(bolt);}
        if(definition.accessible()){g.setColor(UiTheme.BLUE);g.drawOval(x+5,y+height-37,8,8);g.drawArc(x+5,y+height-28,15,15,0,300);g.drawLine(x+12,y+height-28,x+20,y+height-21);}
        devicePin(g,x+width-11,y+height-10,"CAM-"+definition.id(),false);devicePin(g,x+11,y+height-10,"SNR-"+definition.id(),true);
        if(!matching)hits.subList(firstHit,hits.size()).clear();g.setComposite(previous);
    }
    /** Paints an individual clickable equipment marker. 中文：绘制单设备可点击标记。 */
    private void devicePin(Graphics2D g,double x,double y,String id,boolean sensor){
        DeviceSnapshot device=devices.get(id);boolean healthy=device==null||device.online();double radius=state.level==Level.OVERVIEW?12:7;
        g.setColor(healthy?Color.WHITE:UiTheme.RED_SOFT);g.fill(new Ellipse2D.Double(x-radius,y-radius,2*radius,2*radius));
        g.setColor(healthy?(sensor?UiTheme.GREEN:UiTheme.BLUE):UiTheme.RED);g.setStroke(new BasicStroke(1.4f));g.draw(new Ellipse2D.Double(x-radius,y-radius,2*radius,2*radius));
        if(sensor)g.fill(new Ellipse2D.Double(x-2,y-2,4,4));else{g.draw(new Rectangle2D.Double(x-4,y-3,6,6));g.drawLine((int)x+2,(int)y-1,(int)x+5,(int)y-3);g.drawLine((int)x+2,(int)y+1,(int)x+5,(int)y+3);}
        hits.add(new Hit(new Ellipse2D.Double(x-radius-3,y-radius-3,2*radius+6,2*radius+6),"device",id,id));
    }
    /** Paints the reference vehicle silhouette. 中文：绘制参考车辆轮廓。 */
    private void car(Graphics2D original,double x,double y,double scale,Color color,double angle){
        Graphics2D g=(Graphics2D)original.create();g.translate(x,y);g.rotate(angle);g.scale(scale,scale);
        g.setColor(new Color(30,69,103,45));g.fillRoundRect(-9,-19,22,42,6,6);g.setColor(color);g.fillRoundRect(-11,-21,22,42,6,6);
        g.setColor(new Color(203,229,250));g.fillRoundRect(-8,-13,16,10,3,3);g.fillRoundRect(-8,4,16,9,3,3);
        g.setColor(new Color(249,229,171));g.fillRect(-11,-15,3,6);g.fillRect(8,-15,3,6);g.setColor(new Color(217,95,98));g.fillRect(-11,14,3,5);g.fillRect(8,14,3,5);g.dispose();
    }
    /** Animates real simulation phases using the shared clock, never driving business state.
     * 中文：按共享时钟显示真实仿真阶段，不由动画推动业务状态。
     */
    private void movingCars(Graphics2D g){
        int drawn=0;
        for(var trip:trips){
            boolean entry=trip.stage()==ScenarioSimulator.TripStage.ASSIGNED;
            if(!entry&&trip.stage()!=ScenarioSimulator.TripStage.DEPARTING)continue;
            Space space=layout.space(entry?trip.assignedSpaceId():trip.actualSpaceId());if(space==null)continue;
            if(state.level!=Level.OVERVIEW&&!space.zoneId().equals(state.zoneId))continue;
            if(state.level==Level.AISLE&&!space.aisleCode().equals(state.aisle))continue;
            String gateId=entry?trip.entryGateId():trip.exitGateId();MapNode gate=nodes.get("gate:"+gateId);if(gate==null)continue;
            int minutes=entry?trip.entryTravelMinutes():trip.exitTravelMinutes();
            long duration=trip.movementEndsAt()==null?Math.max(1,minutes)*60000L:
                    Math.max(1,Duration.between(trip.stageStartedAt(),trip.movementEndsAt()).toMillis());
            double progress=Math.min(1,Math.max(0,Duration.between(trip.stageStartedAt(),clock.now()).toMillis()/(double)duration));
            List<Point2D> path=new ArrayList<>();
            if(state.level==Level.OVERVIEW&&autoOverview!=null){path.addAll(autoOverview.route(gateId,space.zoneId()));}
            else if(state.level==Level.OVERVIEW){Rectangle2D zone=worldShape(nodes.get("zone:"+space.zoneId())).getBounds2D();double roadY=527;
                path.add(new Point2D.Double(gate.label().x()*1200,gate.label().y()*650));path.add(new Point2D.Double(gate.label().x()*1200,roadY));
                path.add(new Point2D.Double(zone.getCenterX(),roadY));path.add(new Point2D.Double(zone.getCenterX(),zone.getMaxY()-4));
            }else if(state.level==Level.ZONE){path.add(new Point2D.Double(600,610));path.add(new Point2D.Double(600,180));}
            else{path.add(new Point2D.Double(130,342));path.add(new Point2D.Double(1070,342));}
            if(!entry)java.util.Collections.reverse(path);
            double[] pose=interpolate(path,progress);
            boolean waiting=trip.waitReason()!=ScenarioSimulator.TravelWaitReason.NONE;
            car(g,pose[0],pose[1],state.level==Level.OVERVIEW?.77:1.1,waiting?UiTheme.RED:entry?UiTheme.AMBER:UiTheme.BLUE,pose[2]+Math.PI/2);
            // Only blocked cars add a hit region; moving cars must not intercept gate/device clicks.
            // 中文：仅受阻车辆增加命中区，行驶车辆不拦截原有闸口或设备点击。
            if(waiting){
                String caption=trip.plate()+" · "+text("vehicle.wait."+trip.waitReason().name().toLowerCase(java.util.Locale.ROOT));
                hits.add(new Hit(new Rectangle2D.Double(pose[0]-18,pose[1]-18,36,36),"zone",space.zoneId(),caption));
                centered(g,"!",pose[0],pose[1]+5,13,Color.WHITE,true);
            }
            if(++drawn>=24)break;
        }
    }
    /** Interpolates by polyline length, including turns. 中文：按折线长度插值，支持转弯。 */
    private double[] interpolate(List<Point2D> path,double progress){
        double total=0;for(int i=1;i<path.size();i++)total+=path.get(i-1).distance(path.get(i));double remaining=total*progress;
        for(int i=1;i<path.size();i++){Point2D a=path.get(i-1),b=path.get(i);double length=a.distance(b);
            if(remaining<=length||i==path.size()-1){double t=length==0?0:Math.min(1,remaining/length);return new double[]{a.getX()+(b.getX()-a.getX())*t,a.getY()+(b.getY()-a.getY())*t,Math.atan2(b.getY()-a.getY(),b.getX()-a.getX())};}remaining-=length;
        }return new double[]{0,0,0};
    }
}

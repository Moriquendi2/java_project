/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import mia.parking.core.domain.*;
import mia.parking.core.domain.AirportLayout.Space;
import mia.parking.core.port.Clock;

/** Compact reference-style aisle inventory without one Swing control per parking space.
 * 中文：参考 HTML 的紧凑车道清单，不为每个车位创建 Swing 控件。
 */
final class SpaceInventoryPanel extends JPanel {
    /** Retains selection and native scrolling across language changes. 中文：跨语言重建保留选择和原生滚动。 */
    static final class State { String zoneId,selectedId; int scrollY; }
    /** Shares tile geometry between painting and hit testing. 中文：绘图与点击共用车位几何。 */
    private record Tile(Space definition,Rectangle bounds) { }
    /** Captures the first visual row of an aisle. 中文：保存车道首行的位置和数量。 */
    private record Aisle(String id,int count,int y) { }
    private final UiLanguage language;
    private final State state;
    private final Clock clock;
    private final Consumer<String> details;
    private final Map<String,List<Space>> groups=new LinkedHashMap<>();
    private Map<String,ParkingSpace> spaces=Map.of();
    private final List<Tile> tiles=new ArrayList<>();
    private final List<Aisle> aisles=new ArrayList<>();
    private final Grid grid=new Grid();
    private final JScrollPane scroll=new JScrollPane(grid);
    private final int pendingScroll;
    private boolean restoreScroll=true;
    private int geometryWidth=-1,contentHeight;
    private String query="",status="all",feature="all",category="all",hover;

    /** Creates a view for one configured zone. 中文：为一个实际分区创建车位清单。 */
    SpaceInventoryPanel(AirportLayout layout,String zoneId,UiLanguage language,Clock clock,State state,Consumer<String> details){
        super(new BorderLayout());this.language=language;this.clock=clock;this.state=state;this.details=details;
        if(!java.util.Objects.equals(state.zoneId,zoneId)){state.zoneId=zoneId;state.selectedId=null;state.scrollY=0;}
        pendingScroll=state.scrollY;
        layout.spaces().stream().filter(s->s.zoneId().equals(zoneId)).forEach(s->groups.computeIfAbsent(s.aisleCode(),id->new ArrayList<>()).add(s));
        setOpaque(false);setAlignmentX(LEFT_ALIGNMENT);scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.getVerticalScrollBar().setUnitIncrement(28);
        scroll.getViewport().addChangeListener(e->{if(!restoreScroll)state.scrollY=scroll.getViewport().getViewPosition().y;});
        int rows=groups.values().stream().mapToInt(g->(g.size()+11)/12).sum();
        setPreferredSize(new Dimension(1100,Math.max(90,Math.min(420,rows*67+6))));
        add(scroll,BorderLayout.CENTER);
    }
    /** Restores scrolling after the viewport obtains its size. 中文：视口布局完成后恢复滚动位置。 */
    @Override public void doLayout(){super.doLayout();if(restoreScroll&&scroll.getHeight()>0){scroll.doLayout();scroll.getViewport().doLayout();
        scroll.getViewport().setViewPosition(new Point(0,pendingScroll));restoreScroll=false;state.scrollY=scroll.getViewport().getViewPosition().y;}}
    /** Refreshes business data without rebuilding controls. 中文：仅更新业务数据，不重建控件。 */
    void update(DashboardSnapshot snapshot){spaces=snapshot.spaces().stream().collect(java.util.stream.Collectors.toMap(ParkingSpace::id,s->s));grid.repaint();}
    /** Applies independent inventory predicates. 中文：应用独立的车位清单筛选条件。 */
    void setFilter(String query,String status,String feature,String category){this.query=query.trim().toLowerCase(java.util.Locale.ROOT);
        this.status=status;this.feature=feature;this.category=category;grid.repaint();}
    /** Animates pending spaces using the shared simulation clock. 中文：使用共享模拟时钟绘制待停闪烁。 */
    void animate(){grid.repaint();}
    /** Tests whether a space is actionable under the current filters. 中文：判断车位是否符合当前筛选并可操作。 */
    private boolean matches(ParkingSpace space){return space!=null&&(query.isEmpty()||(space.id()+" "+space.assignedPlate()).toLowerCase(java.util.Locale.ROOT).contains(query))
            &&(status.equals("all")||status.equals(space.status().name()))
            &&(feature.equals("all")||feature.equals("accessible")&&space.accessible()||feature.equals("charging")&&space.charging())
            &&(category.equals("all")||category.equals(space.category().name()));}
    /** Reflows actual aisles into at most twelve tiles per row. 中文：把实际车道排成每行最多十二个车位。 */
    private void geometry(int width){if(width==geometryWidth)return;geometryWidth=width;tiles.clear();aisles.clear();
        int columns=Math.max(1,Math.min(12,(width-112+6)/56));double cell=(Math.max(56,width-112)+6.0)/columns;int y=3;
        for(var group:groups.entrySet()){aisles.add(new Aisle(group.getKey(),group.getValue().size(),y));
            for(int i=0;i<group.getValue().size();i++)tiles.add(new Tile(group.getValue().get(i),new Rectangle(112+(int)(i%columns*cell),y+i/columns*67,(int)cell-6,51)));
            y+=((group.getValue().size()+columns-1)/columns)*67;
        }contentHeight=Math.max(90,y+3);
    }
    /** Resolves pointer hits through the exact painted rectangles. 中文：按实际绘制矩形解析鼠标命中。 */
    private Tile hit(Point point){geometry(grid.getWidth());return tiles.stream().filter(t->t.bounds().contains(point)&&matches(spaces.get(t.definition().id()))).findFirst().orElse(null);}
    /** Opens a space through the shared business-details action. 中文：通过共享业务详情入口打开车位。 */
    private void open(Tile tile){state.selectedId=tile.definition().id();grid.requestFocusInWindow();grid.repaint();details.accept(state.selectedId);}
    /** Reads localized UI copy. 中文：读取当前语言文案。 */
    private String text(String key){return UiText.text(language,key);}
    /** Returns the same state palette as the overview. 中文：返回与总览一致的状态配色。 */
    private Color color(ParkingSpaceStatus status){return switch(status){case FREE->new Color(233,237,242);case RESERVED->new Color(226,250,241);
        case OCCUPIED->new Color(219,245,234);case MISPARKED->new Color(255,229,232);case OVERDUE->new Color(255,240,217);case DISABLED->new Color(83,97,115);};}
    /** Fits long business identifiers inside a tile; the tooltip retains their full value.
     * 中文：缩略过长业务编号，悬停提示保留完整内容。
     */
    private void centered(Graphics2D g,String value,Rectangle box,int baseline){String shown=value;while(shown.length()>1&&g.getFontMetrics().stringWidth(shown)>box.width-10)shown=shown.substring(0,shown.length()-2)+"…";
        g.drawString(shown,box.x+(box.width-g.getFontMetrics().stringWidth(shown))/2,baseline);}

    /** Paints only visible rows and provides mouse and keyboard access. 中文：仅绘制可见行，并支持鼠标及键盘操作。 */
    private final class Grid extends JPanel implements Scrollable {
        /** Installs inventory interactions. 中文：安装车位清单交互。 */
        Grid(){setBackground(UiTheme.SURFACE);setFocusable(true);setToolTipText("");getAccessibleContext().setAccessibleName(text("inventory.title"));
            MouseAdapter mouse=new MouseAdapter(){
                /** Opens a matching tile. 中文：打开符合筛选的车位。 */
                @Override public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)){Tile tile=hit(e.getPoint());if(tile!=null)open(tile);}}
                /** Updates pointer feedback. 中文：更新指针反馈。 */
                @Override public void mouseMoved(MouseEvent e){Tile tile=hit(e.getPoint());hover=tile==null?null:tile.definition().id();setCursor(tile==null?Cursor.getDefaultCursor():Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));repaint();}
                /** Clears hover after leaving the grid. 中文：移出网格时清除悬停。 */
                @Override public void mouseExited(MouseEvent e){hover=null;repaint();}
            };addMouseListener(mouse);addMouseMotionListener(mouse);
            addKeyListener(new KeyAdapter(){
                /** Moves the tile selection or opens its details. 中文：移动选择或打开车位详情。 */
                @Override public void keyPressed(KeyEvent e){geometry(getWidth());List<Tile> available=tiles.stream().filter(t->matches(spaces.get(t.definition().id()))).toList();if(available.isEmpty())return;
                    int index=0;for(int i=0;i<available.size();i++)if(available.get(i).definition().id().equals(state.selectedId))index=i;
                    int columns=Math.max(1,Math.min(12,(getWidth()-112+6)/56));int step=switch(e.getKeyCode()){case KeyEvent.VK_LEFT->-1;case KeyEvent.VK_RIGHT->1;case KeyEvent.VK_UP->-columns;case KeyEvent.VK_DOWN->columns;default->0;};
                    if(e.getKeyCode()==KeyEvent.VK_ENTER||e.getKeyCode()==KeyEvent.VK_SPACE){open(available.get(index));e.consume();}
                    else if(step!=0){Tile tile=available.get(Math.max(0,Math.min(available.size()-1,index+step)));state.selectedId=tile.definition().id();scrollRectToVisible(tile.bounds());repaint();e.consume();}}
            });
        }
        /** Supplies complete space data under the pointer. 中文：提供鼠标下车位的完整提示。 */
        @Override public String getToolTipText(MouseEvent e){Tile tile=hit(e.getPoint());if(tile==null)return null;ParkingSpace s=spaces.get(tile.definition().id());
            return s.id()+" · "+text("status."+s.status().name().toLowerCase(java.util.Locale.ROOT))+" · "+(s.assignedPlate()==null?"—":s.assignedPlate());}
        /** Computes height from the actual current width. 中文：按实际当前宽度计算内容高度。 */
        @Override public Dimension getPreferredSize(){int width=getParent()==null?1000:Math.max(1,getParent().getWidth());geometry(width);return new Dimension(width,contentHeight);}
        /** Draws compact aisle labels and clipped, interactive space tiles. 中文：绘制紧凑车道标签和按可见范围裁剪的交互车位。 */
        @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);geometry(getWidth());Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);Rectangle clip=g.getClipBounds();
            if(groups.isEmpty()){g.setColor(UiTheme.MUTED);g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,12));g.drawString(text("inventory.empty"),12,38);}
            for(Aisle aisle:aisles){if(aisle.y()+60<clip.y||aisle.y()>clip.y+clip.height)continue;g.setColor(UiTheme.MUTED);g.setFont(UiTheme.SMALL_BOLD);
                String name=text("map.aisle")+" "+aisle.id();centered(g,name,new Rectangle(0,aisle.y(),105,51),aisle.y()+14);
                g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,10));g.drawString(text("map.aisle.count").formatted(aisle.count()),0,aisle.y()+29);
                List<ParkingSpace> members=groups.get(aisle.id()).stream().map(s->spaces.get(s.id())).filter(java.util.Objects::nonNull).toList();
                long free=members.stream().filter(s->s.status()==ParkingSpaceStatus.FREE).count(),off=members.stream().filter(s->s.status()==ParkingSpaceStatus.DISABLED).count();
                long used=members.size()-free-off;g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,9));
                g.drawString(text("inventory.aisleStats").formatted(members.isEmpty()?0:used*100/members.size(),free,off),0,aisle.y()+44);}
            for(Tile tile:tiles){Rectangle box=tile.bounds();if(!clip.intersects(box))continue;ParkingSpace space=spaces.get(tile.definition().id());if(space==null)continue;
                boolean match=matches(space);g.setComposite(AlphaComposite.SrcOver.derive(match?1f:.2f));Color fill=color(space.status());
                if(space.status()==ParkingSpaceStatus.RESERVED&&clock.now().toEpochMilli()%1200<600)fill=new Color(181,239,215);
                g.setColor(fill);g.fillRoundRect(box.x,box.y,box.width,box.height,8,8);g.setColor(space.status()==ParkingSpaceStatus.DISABLED?new Color(54,66,84):new Color(190,204,220));
                if(tile.definition().id().equals(hover)||tile.definition().id().equals(state.selectedId))g.setColor(UiTheme.BLUE);
                g.drawRoundRect(box.x,box.y,box.width-1,box.height-1,8,8);g.setColor(space.status()==ParkingSpaceStatus.DISABLED?Color.WHITE:UiTheme.INK);
                g.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,10));centered(g,space.id(),box,box.y+19);
                g.setFont(new Font(UiTheme.FONT_FAMILY,Font.PLAIN,9));String tiny=space.assignedPlate();
                if(tiny==null||tiny.isBlank())tiny=space.status()==ParkingSpaceStatus.FREE?"—":text("status."+space.status().name().toLowerCase(java.util.Locale.ROOT));centered(g,tiny,box,box.y+37);
                g.setColor(space.status()==ParkingSpaceStatus.DISABLED?Color.WHITE:UiTheme.BLUE);g.setStroke(new BasicStroke(1.3f));
                if(space.charging()){int x=box.x+box.width-8,y=box.y+3;g.drawLine(x+2,y,x-2,y+5);g.drawLine(x-2,y+5,x+2,y+5);g.drawLine(x+2,y+5,x-2,y+10);}
                if(space.accessible()){int x=box.x+4,y=box.y+4;g.drawOval(x+2,y,3,3);g.drawLine(x+3,y+4,x+3,y+9);g.drawLine(x+3,y+7,x+8,y+7);g.drawArc(x,y+6,8,8,80,280);}
            }g.dispose();}
        /** Tracks the available card width. 中文：跟随卡片可用宽度。 */
        @Override public boolean getScrollableTracksViewportWidth(){return true;}
        /** Retains complete content height. 中文：保留完整内容高度。 */
        @Override public boolean getScrollableTracksViewportHeight(){return false;}
        /** Supplies the initial viewport size. 中文：提供初始视口尺寸。 */
        @Override public Dimension getPreferredScrollableViewportSize(){return new Dimension(1000,300);}
        /** Supplies a small scrolling step. 中文：提供小步滚动距离。 */
        @Override public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 28;}
        /** Supplies a page scrolling step. 中文：提供整页滚动距离。 */
        @Override public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(28,r.height-28);}
    }
}

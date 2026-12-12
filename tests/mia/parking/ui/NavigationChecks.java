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
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Full-label navigation visibility, resize stability and real module actions.
 * 中文：完整名称导航的可见性、缩放稳定性及真实模块操作检查。 */
public final class NavigationChecks {
    private static int checks;
    /** Utility entry. 中文：测试入口不实例化。 */
    private NavigationChecks() { }
    /** Tests both actual airport XML layouts. 中文：验证两套实际机场 XML。 */
    public static void main(String[] args)throws Exception{for(String airport:List.of("mia","regional")){Path xml=Path.of("config/"+airport+".xml");AirportLayout layout=AirportXmlFixture.read(xml);SwingUtilities.invokeAndWait(()->check(layout,xml));}System.out.println("PASS: "+checks+" wrapping navigation visibility, resizing and module assertions");}
    /** Exercises full labels and row height at all supported widths. 中文：在所有目标宽度检查完整名称及行高。 */
    private static void check(AirportLayout airport,Path xml){var clock=new SimulationClock(Instant.parse("2026-12-12T04:00:00Z"));var repository=new InMemoryParkingRepository(airport,clock);var devices=new SimulatedDeviceGateway();devices.configure(airport,clock);var service=new DefaultParkingControlService(repository,new InMemorySnapshotStore(),clock,devices,SiteLayoutImporter.offlineTariff(xml,repository));
        try(var simulator=new ScenarioSimulator(service,devices,clock,airport)){var view=new ControlCenterView(service,devices,clock,simulator);pause(view);try{
            for(UiLanguage language:UiLanguage.values()){
                view.restorePresentation(language,"dashboard");WrappingNavigation navigation=find(view);Component[] original=navigation.getComponents();
                for(int width:new int[]{1920,1360,1080,1360,1920}){
                    view.setSize(width,width==1920?1080:width==1360?850:700);for(int pass=0;pass<4;pass++){invalidate(view);layout(view);}
                    require(navigation==find(view),"resize never rebuilds navigation");require(navigation.getComponentCount()==10,"all ten modules visible");
                    List<Integer> rows=new ArrayList<>();
                    for(int i=0;i<10;i++){
                        JButton button=(JButton)navigation.getComponent(i);require(button==original[i],"resize retains button identity and focus target");
                        String key=List.of("nav.dashboard","nav.spaces","nav.devices","nav.simulation","nav.vehicles","nav.security","nav.backup","nav.fees","nav.users","nav.logs").get(i);
                        require(button.getText().equals(UiText.text(language,key)),"full untranslated-or-localized module name retained");
                        require(button.isFocusable(),"keyboard target remains focusable");
                        Rectangle b=button.getBounds();require(b.x>=0&&b.y>=0&&b.x+b.width<=navigation.getWidth()&&b.y+b.height<=navigation.getHeight(),"button entirely inside navigation");
                        require(b.height==44,"consistent compact button height");
                        int needed=button.getFontMetrics(button.getFont()).stringWidth(button.getText())+button.getIcon().getIconWidth()+button.getIconTextGap();
                        require(b.width>=needed,"complete label and icon fit");if(!rows.contains(b.y))rows.add(b.y);
                        for(int j=0;j<i;j++)require(!b.intersects(navigation.getComponent(j).getBounds()),"navigation buttons never overlap");
                        if(i>0)require(b.y>original[i-1].getY()||b.y==original[i-1].getY()&&b.x>original[i-1].getX(),"module order preserved across rows");
                    }
                    for(int row:rows){
                        List<Component> buttons=java.util.Arrays.stream(original).filter(c->c.getY()==row).toList();
                        require(buttons.getFirst().getX()==navigation.getInsets().left,"row begins at left inset");
                        Component last=buttons.getLast();
                        require(last.getX()+last.getWidth()==navigation.getWidth()-navigation.getInsets().right,"every row fills available width");
                        int minExtra=Integer.MAX_VALUE,maxExtra=Integer.MIN_VALUE;
                        for(Component button:buttons){int extra=button.getWidth()-button.getPreferredSize().width;minExtra=Math.min(minExtra,extra);maxExtra=Math.max(maxExtra,extra);}
                        require(maxExtra-minExtra<=1,"surplus width is shared evenly");
                    }
                    require(navigation.getHeight()==navigation.getPreferredSize().height,"header reserves exact wrapped height");
                    require(rows.size()<3,"normal windows need at most two rows");if(width==1920)require(rows.size()==1,"wide window fits one complete row");
                    for(Container p=navigation.getParent();p!=null;p=p.getParent())require(!(p instanceof JScrollPane),"navigation is not inside a scroll container");
                    JScrollPane content=(JScrollPane)java.util.Arrays.stream(view.getComponents()).filter(c->c instanceof JScrollPane).findFirst().orElseThrow();
                    require(content.getY()>=SwingUtilities.convertPoint(navigation,0,navigation.getHeight(),view).y,"wrapped header does not overlap page content");
                    render(navigation,airport.id()+"-"+language+"-"+width);
                }
                for(Component component:navigation.getComponents()){JButton button=(JButton)component;button.doClick(0);require(button.getForeground().equals(UiTheme.BLUE),"clicked module highlighted");require(button.getBackground().equals(UiTheme.BLUE_SOFT)||button.getBackground().equals(new Color(246,249,255)),"clicked module background");}
                view.restorePresentation(language,"vehicles");JTextField plate=components(view,JTextField.class).stream().filter(f->"MIA-5826".equals(f.getText())).findFirst().orElseThrow();plate.setText("NAV-DRAFT");
                view.setSize(1080,700);for(int pass=0;pass<3;pass++){invalidate(view);layout(view);}require(plate.getText().equals("NAV-DRAFT"),"resizing preserves draft");
                JComboBox<?> selector=components(view,JComboBox.class).stream().filter(c->"header.language".equals(c.getName())).findFirst().orElseThrow();selector.setSelectedItem(language==UiLanguage.ENGLISH?UiLanguage.CHINESE:UiLanguage.ENGLISH);
                require(view.currentModule().equals("vehicles")&&components(view,JTextField.class).stream().anyMatch(f->"NAV-DRAFT".equals(f.getText())),"language switching retains current module and draft");
                plate=components(view,JTextField.class).stream().filter(f->"NAV-DRAFT".equals(f.getText())).findFirst().orElseThrow();plate.setText("MIA-5826");
            }
        }finally{view.stop();}}catch(Exception failure){throw new IllegalStateException(failure);}}
    /** Finds the actual navigation component. 中文：查找实际导航组件。 */
    private static WrappingNavigation find(Container root){return components(root,WrappingNavigation.class).getFirst();}
    /** Stops only acceptance view timers. 中文：仅停止验收界面计时器。 */
    private static void pause(ControlCenterView view)throws Exception{for(String name:List.of("liveTimer","animationTimer")){var field=ControlCenterView.class.getDeclaredField(name);field.setAccessible(true);((Timer)field.get(view)).stop();}}
    /** Collects matching controls. 中文：收集匹配控件。 */
    private static <T>List<T> components(Container root,Class<T> type){var found=new ArrayList<T>();for(Component c:root.getComponents()){if(type.isInstance(c))found.add(type.cast(c));if(c instanceof Container child)found.addAll(components(child,type));}return found;}
    /** Clears cached layout dimensions for deterministic resize checks. 中文：清除布局缓存以确定性验证缩放。 */
    private static void invalidate(Container root){root.invalidate();for(Component c:root.getComponents())if(c instanceof Container child)invalidate(child);}
    /** Lays out nested containers. 中文：布局嵌套容器。 */
    private static void layout(Container root){root.doLayout();for(Component c:root.getComponents())if(c instanceof Container child)layout(child);}
    /** Saves exact navigation strip renders. 中文：保存实际导航条截图。 */
    private static void render(JPanel panel,String name)throws Exception{var image=new BufferedImage(panel.getWidth(),panel.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();panel.printAll(g);g.dispose();ImageIO.write(image,"png",Path.of("out/checks/navigation-"+name+".png").toFile());}
    /** Counts behavioral assertions. 中文：统计行为断言。 */
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}

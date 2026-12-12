/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.*;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.*;

/** Guards stable dashboard controls and real native focus during incremental updates.
 * 中文：验证总览增量刷新保留控件及真实原生焦点。 */
public final class DashboardRefreshChecks {
    private static int checks;
    /** Utility entry. 中文：测试入口不实例化。 */
    private DashboardRefreshChecks() { }
    /** Optional native mode verifies actual focus transfers in disposable memory windows.
     * 中文：可选原生模式使用独立内存窗口验证真实焦点转移。 */
    public static void main(String[] args)throws Exception{
        boolean nativeMode=args.length>0&&args[0].equals("--native");
        for(String airport:List.of("mia","regional"))for(UiLanguage language:UiLanguage.values())check(AirportXmlFixture.read(Path.of("config/"+airport+".xml")),language,nativeMode);
        System.out.println("PASS: "+checks+" dashboard incremental refresh "+(nativeMode?"and native focus":"identity and live data")+" assertions");
    }
    /** Exercises running/paused actions and both successful and rejected entries.
     * 中文：覆盖运行/暂停操作及入场成功、拒绝两条路径。 */
    private static void check(AirportLayout airport,UiLanguage language,boolean nativeMode)throws Exception{
        var clock=new SimulationClock(Instant.parse("2026-12-12T06:00:00Z"));var repository=new InMemoryParkingRepository(airport,clock);var devices=new SimulatedDeviceGateway();devices.configure(airport,clock);
        var service=new DefaultParkingControlService(repository,new InMemorySnapshotStore(),clock,devices);
        try(var simulator=new ScenarioSimulator(service,devices,clock,airport)){
            simulator.configure(new SimulationSettings(8,3600,30,3,1,Map.of(airport.zones().getFirst().id(),1),0,SimulationSettings.Anomaly.NONE));
            ControlCenterView[] holder=new ControlCenterView[1];JFrame[] frame=new JFrame[1];
            SwingUtilities.invokeAndWait(()->{holder[0]=new ControlCenterView(service,devices,clock,simulator);holder[0].restorePresentation(language,"dashboard");for(String name:List.of("liveTimer","animationTimer"))((Timer)field(holder[0],name)).stop();if(nativeMode){frame[0]=new JFrame("Dashboard focus check");frame[0].setContentPane(holder[0]);frame[0].setSize(1360,950);frame[0].setLocationRelativeTo(null);frame[0].setVisible(true);}});
            ControlCenterView view=holder[0];
            try{
                awaitIdle(view);
                require(UiText.text(language,"dashboard.title").equals(language==UiLanguage.CHINESE?"机场停车场":"Airport Parking"),"simplified localized heading");
                Component selector=find(view,"header.language");Object map=field(view,"dashboardMap");
                for(String action:List.of("dashboard.start","dashboard.pause","dashboard.step","dashboard.spawn","dashboard.start","dashboard.spawn","dashboard.spawn")){
                    JButton button=(JButton)find(view,action);AtomicInteger unexpectedFocus=new AtomicInteger();
                    PropertyChangeListener listener=event->{if(event.getNewValue()==selector)unexpectedFocus.incrementAndGet();};
                    if(nativeMode){focus(button);KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("focusOwner",listener);}
                    try{
                        SwingUtilities.invokeAndWait(()->{
                            int count=simulator.activeVehicleCount();boolean running=simulator.isRunning();var settings=simulator.settings();double rate=clock.rate();
                            button.doClick(0);
                            if(action.equals("dashboard.spawn")){
                                require(simulator.activeVehicleCount()==count+1,"spawn immediately adds one visible trip");
                                require(simulator.isRunning()==running&&clock.rate()==rate,"spawn retains running state and clock rate");
                                require(simulator.settings().equals(settings),"spawn preserves configured traffic settings");
                                require(((JLabel)find(view,"dashboard.entry.feedback")).getText().isEmpty(),"accepted entry clears feedback");
                            }
                            require(button==find(view,action),"clicked button instance preserved: "+action);
                            require(selector==find(view,"header.language"),"language selector instance preserved");
                            require(map==field(view,"dashboardMap"),"map and toolbar not rebuilt");
                            require(view.currentLanguage()==language&&view.currentModule().equals("dashboard"),"presentation remains selected");
                            JLabel status=(JLabel)field(view,"dashboardClockLabel");
                            require(status.getText().startsWith(UiText.text(language,simulator.isRunning()?"sim.running":"sim.paused")),"status text follows actual simulator state");
                            require(status.getForeground().equals(simulator.isRunning()?UiTheme.GREEN:UiTheme.MUTED),"status color follows actual simulator state");
                            require(((JComboBox<?>)field(view,"dashboardRate")).getSelectedItem().equals(simulator.settings().timeMultiplier()),"retained speed selector reflects actual settings");
                            DashboardSnapshot displayed=(DashboardSnapshot)field(map,"snapshot");require(displayed.activeSessions()==service.getDashboardSnapshot().activeSessions(),"map receives updated session data");
                        });
                        if(nativeMode){Thread.sleep(100);SwingUtilities.invokeAndWait(()->{require(button.isFocusOwner(),"focus remains on clicked button");require(!selector.isFocusOwner()&&unexpectedFocus.get()==0,"no transient language focus flash");});}
                    }finally{if(nativeMode)KeyboardFocusManager.getCurrentKeyboardFocusManager().removePropertyChangeListener("focusOwner",listener);}
                }
                SwingUtilities.invokeAndWait(()->{((JButton)find(view,"dashboard.pause")).doClick(0);service.getSpaces(null).forEach(space->service.setSpaceEnabled(space.id(),false));});
                JButton rejected=(JButton)find(view,"dashboard.spawn");if(nativeMode)focus(rejected);
                int before=service.getActiveSessions().size();
                SwingUtilities.invokeAndWait(()->{rejected.doClick(0);require(service.getActiveSessions().size()==before,"rejected entry creates no extra visit");require(rejected==find(view,"dashboard.spawn")&&map==field(view,"dashboardMap"),"rejected entry still preserves toolbar and map");require(!((JLabel)find(view,"dashboard.entry.feedback")).getText().isBlank(),"rejected entry explains failure");require(!simulator.isRunning(),"rejected paused entry remains paused");});
                if(nativeMode){Thread.sleep(100);SwingUtilities.invokeAndWait(()->require(rejected.isFocusOwner()&&!selector.isFocusOwner(),"rejection does not move focus to language"));}
                SwingUtilities.invokeAndWait(()->{((JComboBox<?>)find(view,"header.language")).setSelectedItem(language==UiLanguage.ENGLISH?UiLanguage.CHINESE:UiLanguage.ENGLISH);require(view.currentLanguage()!=language,"real language switching remains enabled");});
            }finally{SwingUtilities.invokeAndWait(()->{view.stop();if(frame[0]!=null)frame[0].dispose();});}
        }
    }
    /** Focuses a visible toolbar button before simulating its click. 中文：点击前先让可见快捷按钮获得焦点。 */
    private static void focus(JButton button)throws Exception{SwingUtilities.invokeAndWait(()->{button.scrollRectToVisible(new Rectangle(0,0,button.getWidth(),button.getHeight()));button.requestFocusInWindow();});Thread.sleep(150);SwingUtilities.invokeAndWait(()->require(button.isFocusOwner(),"button acquired native focus before click"));}
    /** Waits for existing read-only page workers so a live refresh is not intentionally deferred.
     * 中文：等待既有只读页面任务，避免实时刷新因后台繁忙而按设计延后。 */
    private static void awaitIdle(ControlCenterView view)throws Exception{long deadline=System.nanoTime()+java.time.Duration.ofSeconds(15).toNanos();while(System.nanoTime()<deadline){boolean[] idle=new boolean[1];SwingUtilities.invokeAndWait(()->idle[0]=!((BusinessPanel)field(view,"settlementPanel")).busy&&!((BusinessPanel)field(view,"membershipPanel")).busy);if(idle[0])return;Thread.sleep(20);}throw new AssertionError("Page worker timeout");}
    /** Reads existing private presentation state for acceptance only. 中文：仅供验收读取既有私有界面状态。 */
    private static Object field(Object owner,String name){try{var field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);}catch(ReflectiveOperationException failure){throw new AssertionError(failure);}}
    /** Finds an explicitly named control. 中文：查找显式命名控件。 */
    private static Component find(Container root,String name){for(Component c:root.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){Component found=find(child,name);if(found!=null)return found;}}return null;}
    /** Counts meaningful behavioral assertions. 中文：统计行为断言。 */
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}

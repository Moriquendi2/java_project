/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;
import mia.parking.app.ParkingRuntime;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.time.SimulationClock;

/** Real monthly page actions, bilingual renders and optional native acceptance window.
 * 中文：真实月结按钮、中英文渲染及可选原生验收窗口。 */
public final class MonthlyViewChecks {
    /** Utility entry. 中文：测试入口不实例化。 */
    private MonthlyViewChecks() { }
    /** Uses an isolated memory runtime or explicitly supplied SQL test schema.
     * 中文：使用独立内存现场或显式指定 SQL 测试库。 */
    public static void main(String[] args)throws Exception{
        boolean nativeWindow=args.length>0&&args[0].equals("--native");
        var clock=new SimulationClock(Instant.parse("2026-10-31T08:00:00Z"));
        JdbcParkingRepository repo=null;
        if(args.length>1){Path config=Path.of(args[1]);var p=new java.util.Properties();try(var in=Files.newInputStream(config)){p.load(in);}if(!p.getProperty("jdbc.url","").matches("jdbc:mysql://[^/]+/[A-Za-z0-9_]+_test(?:\\?.*)?"))throw new IllegalArgumentException("Explicit _test schema required");repo=new JdbcParkingRepository(config,clock);}
        var layout=repo==null?AirportXmlFixture.read(Path.of("config/mia.xml")):repo.loadAirportLayout();
        Path dir=Files.createTempDirectory(Path.of("out/checks"),"monthly-ui-").toAbsolutePath();
        var runtime=new ParkingRuntime(layout,dir,false,clock,repo);var service=runtime.service();var devices=runtime.devices();
        String member="UI-EMP-"+java.util.UUID.randomUUID().toString().substring(0,8);
        service.createMembership(new Membership(member,UserCategory.AIRPORT_EMPLOYEE,clock.now().minusSeconds(1),null,true));
        var entry=service.handleEntry(new EntryRequest("UI-MONTHLY","CAR",UserCategory.AIRPORT_EMPLOYEE,member,layout.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().orElseThrow().id(),null,layout.terminals().getFirst().id(),null,Duration.ofHours(3),false,false));
        if(!entry.accepted())throw new AssertionError("UI monthly fixture entry");service.handleSpaceEvent(devices.detectArrival(entry.assignedSpaceId(),"UI-MONTHLY"));clock.advance(Duration.ofMinutes(90));service.handleSpaceEvent(devices.detectDeparture(entry.assignedSpaceId(),"UI-MONTHLY"));service.handleExit(new ExitRequest("UI-MONTHLY",layout.gatesFor(entry.assignedSpaceId(),false).getFirst().id(),"AUTO"));
        clock.restore(clock.now().atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant());
        devices.setMonthlyDebitApproved(false);service.processEmployeeMonthlyBills();
        if(nativeWindow){SwingUtilities.invokeLater(()->{var view=new ControlCenterView(service,devices,clock,runtime.simulator());view.restorePresentation(UiLanguage.CHINESE,"fees");var frame=new JFrame("Monthly acceptance · "+layout.id());frame.setContentPane(view);frame.setSize(1360,850);frame.setMinimumSize(new Dimension(1080,700));frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);frame.addWindowListener(new java.awt.event.WindowAdapter(){/** Stops only this acceptance runtime. 中文：仅关闭此验收现场。 */@Override public void windowClosed(java.awt.event.WindowEvent e){view.stop();runtime.close();System.exit(0);}});frame.setLocationRelativeTo(null);frame.setVisible(true);});return;}
        try(runtime){AtomicReference<SettlementPanel> page=new AtomicReference<>();
            for(var language:UiLanguage.values()){
                SwingUtilities.invokeAndWait(()->page.set(new SettlementPanel(service,devices,clock,runtime.simulator(),language,null)));await(page.get());
                SwingUtilities.invokeAndWait(()->{
                    JTable table=(JTable)find(page.get(),"fees.monthly");if(table.getRowCount()!=1)throw new AssertionError("Monthly bill row");
                    if(((JTable)find(page.get(),"fees.monthly.items")).getRowCount()!=1)throw new AssertionError("Frozen details");
                    if(!((JButton)find(page.get(),"fees.monthly.retry")).isEnabled())throw new AssertionError("Failed bill retry enabled");
                    for(int width:new int[]{1360,1080})render(page.get(),width,width==1360?850:700,"monthly-"+language+"-"+width);
                    page.get().disposePage();
                });
            }
            SwingUtilities.invokeAndWait(()->page.set(new SettlementPanel(service,devices,clock,runtime.simulator(),UiLanguage.CHINESE,null)));await(page.get());devices.setMonthlyDebitApproved(true);
            SwingUtilities.invokeAndWait(()->((JButton)find(page.get(),"fees.monthly.retry")).doClick());await(page.get());
            if(service.getEmployeeMonthlyBills().stream().noneMatch(b->b.membershipId().equals(member)&&b.status()==EmployeeMonthlyBill.Status.PAID))throw new AssertionError("Real retry button collects");
            SwingUtilities.invokeAndWait(()->{if(((JButton)find(page.get(),"fees.monthly.retry")).isEnabled())throw new AssertionError("Paid bill retry disabled");var state=page.get().state();page.get().disposePage();page.set(new SettlementPanel(service,devices,clock,runtime.simulator(),UiLanguage.ENGLISH,state));});await(page.get());
            SwingUtilities.invokeAndWait(()->{if(page.get().state().bill()==null)throw new AssertionError("Language keeps bill selection");page.get().disposePage();});
        }
        System.out.println("PASS: real employee bill retry, frozen details, selection and bilingual 1360/1080 renders");
    }
    /** Finds named Swing controls. 中文：查找有名称的 Swing 控件。 */
    private static Component find(Container root,String name){for(Component c:root.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container child){Component hit=find(child,name);if(hit!=null)return hit;}}return null;}
    /** Waits outside Swing for both retry and refresh. 中文：在 Swing 外等待重试及刷新完成。 */
    private static void await(SettlementPanel page)throws Exception{long deadline=System.nanoTime()+Duration.ofSeconds(15).toNanos();while(System.nanoTime()<deadline){AtomicReference<Boolean> idle=new AtomicReference<>(false);SwingUtilities.invokeAndWait(()->idle.set(!page.busy));if(idle.get())return;Thread.sleep(20);}throw new AssertionError("Monthly page timeout");}
    /** Captures the monthly region inside the actual page scroll viewport.
     * 中文：在真实页面滚动视口内截取员工月结区域。 */
    private static void render(SettlementPanel page,int width,int height,String name){try{
        JScrollPane scroll=new JScrollPane(page);scroll.setSize(width,height);scroll.doLayout();page.setSize(scroll.getViewport().getExtentSize().width,page.getPreferredSize().height);layout(page);scroll.doLayout();
        Component monthly=find(page,"fees.monthly");Point point=SwingUtilities.convertPoint(monthly,0,0,page);scroll.getViewport().setViewPosition(new Point(0,Math.max(0,point.y-65)));
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();scroll.printAll(g);g.dispose();ImageIO.write(image,"png",Path.of("out/checks/"+name+".png").toFile());
    }catch(Exception failure){throw new IllegalStateException(failure);}}
    /** Lays out nested containers. 中文：排列嵌套容器。 */
    private static void layout(Container root){root.doLayout();for(Component c:root.getComponents())if(c instanceof Container child)layout(child);}
}

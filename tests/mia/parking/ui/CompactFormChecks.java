/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.lang.reflect.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import mia.parking.core.*;
import mia.parking.core.domain.*;
import mia.parking.infrastructure.persistence.*;
import mia.parking.infrastructure.recovery.InMemorySnapshotStore;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;

/** Checks responsive form geometry and unchanged real actions. 中文：检查响应式表单几何及原有真实操作。 */
public final class CompactFormChecks {
    private static int checks;
    /** Utility entry. 中文：测试入口不实例化。 */
    private CompactFormChecks() { }
    /** Exercises both configured airports on Swing. 中文：在 Swing 中验证两套机场配置。 */
    public static void main(String[] args)throws Exception{
        for(String airport:List.of("mia","regional")){var path=Path.of("config/"+airport+".xml");var layout=AirportXmlFixture.read(path);SwingUtilities.invokeAndWait(()->check(layout,path));}
        System.out.println("PASS: "+checks+" compact form geometry, drafts and real action assertions");
    }
    /** Covers screen sizes, draft retention and existing submit buttons. 中文：覆盖窗口尺寸、草稿保留及现有提交按钮。 */
    private static void check(AirportLayout airport,Path xml){
        var clock=new SimulationClock(Instant.parse("2026-12-12T02:00:00Z"));var repo=new InMemoryParkingRepository(airport,clock);var devices=new SimulatedDeviceGateway();devices.configure(airport,clock);
        var service=new DefaultParkingControlService(repo,new InMemorySnapshotStore(),clock,devices,SiteLayoutImporter.offlineTariff(xml,repo));
        try(var simulator=new ScenarioSimulator(service,devices,clock,airport)){
            var view=new ControlCenterView(service,devices,clock,simulator);pause(view);
            try{
                for(var language:UiLanguage.values())for(String module:List.of("simulation","vehicles","security")){
                    view.restorePresentation(language,module);
                    int wideHeight=0;
                    for(int width:new int[]{1920,1360,1080,1920}){
                        view.setSize(width,width==1920?1080:width==1360?850:700);
                        for(int pass=0;pass<4;pass++){invalidate(view);layout(view);}
                        var form=forms(view).stream().filter(f->f.getName().equals(module.equals("simulation")?"simulation.parameters":module.equals("vehicles")?"vehicle.parameters":"patrol.parameters")).findFirst().orElseThrow();
                        require(form.getWidth()>600,"form fills usable width");
                        require(form.getY()+form.getHeight()<=form.getParent().getHeight(),"wrapped form fits card");
                        for(var input:components(form,JComponent.class))if(input instanceof JTextField||input instanceof JComboBox<?>||input instanceof JSpinner){
                            int limit=280;
                            require(input.getWidth()>0&&input.getWidth()<=limit,"bounded input width");
                            Rectangle b=SwingUtilities.convertRectangle(input.getParent(),input.getBounds(),form);
                            require(b.x>=0&&b.y>=0&&b.x+b.width<=form.getWidth()&&b.y+b.height<=form.getHeight(),"input inside form");
                        }
                        for(var control:components(form,JComponent.class))if(control.getParent()!=null&&control.getParent().getClass().getName().endsWith("CompactForm$Field")){
                            if(control instanceof JLabel)continue;
                            require(control.getHeight()==(control instanceof JScrollPane?112:32),"uniform outer input height");
                            require(Color.WHITE.equals(control.getBackground()),"uniform white input surface");
                            require(control.getWidth()<= (control instanceof JScrollPane?580:280),"uniform column width or two-column note");
                        }
                        JPanel card=(JPanel)form.getParent();
                        for(var button:components(card,JButton.class))if(!(button.getParent() instanceof JSpinner)){
                            Rectangle b=SwingUtilities.convertRectangle(button.getParent(),button.getBounds(),card);
                            require(b.y+b.height<=card.getHeight(),"action button not clipped");
                        }
                        if(width==1920&&wideHeight==0)wideHeight=form.getHeight();
                        if(width==1080)require(form.getHeight()>=wideHeight,"narrow layout grows naturally");
                        if(width==1920)require(form.getHeight()==wideHeight,"growing window restores compact height");
                        render(card,airport.id()+"-"+module+"-"+language+"-"+width);
                    }
                }
                view.restorePresentation(UiLanguage.CHINESE,"vehicles");
                input(view,"vehicle.parameters",UiText.text(UiLanguage.CHINESE,"vehicle.plate"),JTextField.class).setText("COMPACT-CAR");
                refresh(view);view.restorePresentation(UiLanguage.ENGLISH,"vehicles");
                require(input(view,"vehicle.parameters",UiText.text(UiLanguage.ENGLISH,"vehicle.plate"),JTextField.class).getText().equals("COMPACT-CAR"),"vehicle draft survives refresh/language");
                click(view,UiText.text(UiLanguage.ENGLISH,"vehicle.register"));require(service.getActiveSessions().stream().anyMatch(s->s.entry().plate().equals("COMPACT-CAR")),"real registration action");
                String report="COMPACT-PATROL\n第二行说明\n"+"Long report details ".repeat(30);
                view.restorePresentation(UiLanguage.CHINESE,"security");note(view).setText(report);refresh(view);view.restorePresentation(UiLanguage.ENGLISH,"security");
                require(note(view).getText().equals(report),"multiline patrol draft survives refresh/language");
                require(note(view).getLineWrap()&&note(view).getWrapStyleWord(),"note wraps complete text");
                click(view,UiText.text(UiLanguage.ENGLISH,"patrol.submit"));require(service.getDashboardSnapshot().recentIncidents().stream().anyMatch(i->i.message().equals(report)),"real patrol action preserves newlines");
                require(components(view,ReportTextArea.class).stream().anyMatch(area->!area.isEditable()&&report.equals(area.getText())),"submitted report displays complete wrapped text");
                for(int pass=0;pass<4;pass++){invalidate(view);layout(view);}
                var paragraph=components(view,ReportTextArea.class).stream().filter(area->!area.isEditable()&&report.equals(area.getText())).findFirst().orElseThrow();
                require(paragraph.getHeight()>FormInputStyle.HEIGHT&&paragraph.getHeight()<1000,"submitted multiline report gets bounded content height");
                require(ReportTextArea.error(" \n ",UiLanguage.ENGLISH)!=null,"blank multiline note rejected");
                require(ReportTextArea.error("😀".repeat(1000),UiLanguage.ENGLISH)==null,"1000 Unicode characters accepted");
                require(ReportTextArea.error("😀".repeat(1001),UiLanguage.CHINESE)!=null,"overlong Unicode note rejected without truncation");
                view.restorePresentation(UiLanguage.CHINESE,"simulation");input(view,"simulation.parameters",UiText.text(UiLanguage.CHINESE,"sim.concurrent"),JSpinner.class).setValue(17);refresh(view);view.restorePresentation(UiLanguage.ENGLISH,"simulation");
                require(input(view,"simulation.parameters",UiText.text(UiLanguage.ENGLISH,"sim.concurrent"),JSpinner.class).getValue().equals(17),"simulation draft survives refresh/language");
                click(view,UiText.text(UiLanguage.ENGLISH,"action.apply"));require(simulator.settings().maxConcurrentVehicles()==17,"real apply action");
                click(view,UiText.text(UiLanguage.ENGLISH,"action.start"));require(simulator.isRunning(),"real start action");click(view,UiText.text(UiLanguage.ENGLISH,"action.pause"));require(!simulator.isRunning(),"real pause action");click(view,UiText.text(UiLanguage.ENGLISH,"action.step"));
                var card=new CompactForm.Card();var large=new CompactForm("large");var group=large.group("Many zones");var shortInput=new JSpinner();group.field("Short",shortInput);for(int i=0;i<20;i++)group.field("Long zone name <"+i+"> with a very long parameter caption",new JSpinner());card.add(large);card.setSize(900,2000);layout(card);layout(card);require(large.getPreferredSize().height>500,"more zones and long labels wrap");
                var inputs=components(large,JSpinner.class);require(SwingUtilities.convertPoint(shortInput,0,0,large).y==SwingUtilities.convertPoint(inputs.get(1),0,0,large).y,"short and wrapped labels align input tops");
                var numeric=new JSpinner(new SpinnerNumberModel(3,0,9,1));FormInputStyle.apply(numeric);
                JButton next=components(numeric,JButton.class).stream().filter(b->b.getName()!=null&&b.getName().contains("Next")).findFirst().orElse(components(numeric,JButton.class).getFirst());next.doClick(0);require(numeric.getValue().equals(4),"styled increment button retains native model action");
                numeric.setEnabled(false);require(!numeric.isEnabled()&&!Color.WHITE.equals(numeric.getBackground()),"disabled input is visually distinct");numeric.setEnabled(true);require(Color.WHITE.equals(numeric.getBackground()),"reenabled input restores white");
                var choices=new JComboBox<>(new String[]{"First","Second"});FormInputStyle.apply(choices);choices.setSelectedIndex(1);require(choices.getSelectedItem().equals("Second"),"styled combo preserves selection");
                @SuppressWarnings("unchecked") var renderer=(ListCellRenderer<String>)choices.getRenderer();Component selected=renderer.getListCellRendererComponent(new JList<String>(),"Second",1,true,false);require(selected.getBackground().equals(UiTheme.BLUE_SOFT),"popup selection has readable theme highlight");
            }finally{view.stop();}
        }catch(Exception failure){throw new IllegalStateException(failure);}
    }
    /** Gets a named form's unchanged input. 中文：取得指定表单内的原有输入项。 */
    private static <T extends JComponent>T input(Container view,String formName,String label,Class<T> type){CompactForm form=forms(view).stream().filter(f->formName.equals(f.getName())).findFirst().orElseThrow();return components(form,type).stream().filter(c->label.equals(c.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();}
    /** Locates compact forms. 中文：查找紧凑表单。 */
    private static List<CompactForm> forms(Container view){return components(view,CompactForm.class);}
    /** Finds the multiline editable report, excluding read-only messages. 中文：查找多行报告编辑器，排除只读显示。 */
    private static ReportTextArea note(Container root){return components(root,ReportTextArea.class).stream().filter(area->"patrol.note".equals(area.getName())).findFirst().orElseThrow();}
    /** Stops only acceptance timers. 中文：仅暂停验收界面的计时器。 */
    private static void pause(ControlCenterView view)throws Exception{for(String name:List.of("liveTimer","animationTimer")){Field f=ControlCenterView.class.getDeclaredField(name);f.setAccessible(true);((Timer)f.get(view)).stop();}}
    /** Refreshes through the existing live method. 中文：通过既有实时刷新方法刷新。 */
    private static void refresh(ControlCenterView view)throws Exception{Method m=ControlCenterView.class.getDeclaredMethod("refreshLivePage");m.setAccessible(true);m.invoke(view);}
    /** Activates an actual visible page button. 中文：执行实际页面按钮。 */
    private static void click(Container view,String title){components(view,JButton.class).stream().filter(b->title.equals(b.getText())&&visible(b)).findFirst().orElseThrow().doClick(0);}
    /** Excludes controls belonging to hidden CardLayout pages. 中文：排除隐藏页面内的同名控件。 */
    private static boolean visible(Component component){for(Component c=component;c!=null;c=c.getParent())if(!c.isVisible())return false;return true;}
    /** Collects matching controls. 中文：收集匹配控件。 */
    private static <T>List<T> components(Container root,Class<T> type){var result=new ArrayList<T>();for(Component c:root.getComponents()){if(type.isInstance(c))result.add(type.cast(c));if(c instanceof Container child)result.addAll(components(child,type));}return result;}
    /** Invalidates cached nested layout measurements. 中文：清除嵌套布局测量缓存。 */
    private static void invalidate(Container root){root.invalidate();for(Component c:root.getComponents())if(c instanceof Container child)invalidate(child);}
    /** Applies nested layout. 中文：执行嵌套布局。 */
    private static void layout(Container root){root.doLayout();for(Component c:root.getComponents())if(c instanceof Container child)layout(child);}
    /** Saves form-card renders for review. 中文：保存表单卡片截图供复核。 */
    private static void render(JPanel card,String name)throws Exception{var image=new BufferedImage(Math.max(1,card.getWidth()),Math.max(1,card.getHeight()),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();card.printAll(g);g.dispose();ImageIO.write(image,"png",Path.of("out/checks/form-"+name+".png").toFile());}
    /** Counts meaningful assertions. 中文：统计行为断言。 */
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}

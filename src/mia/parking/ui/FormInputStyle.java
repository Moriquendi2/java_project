/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.basic.*;
import javax.swing.text.JTextComponent;

/** Local, consistent form styling without changing global look and feel.
 * 中文：局部统一表单样式，不改变全局外观。 */
final class FormInputStyle {
    static final int HEIGHT=32;
    static final Font FONT=new Font(UiTheme.FONT_FAMILY,Font.PLAIN,12);
    private static final Color DISABLED=new Color(242,245,248);
    /** Utility class. 中文：工具类不实例化。 */
    private FormInputStyle() { }
    /** Styles one input while retaining its model and document. 中文：保留模型和文档，仅统一输入外观。 */
    static void apply(JComponent input){
        input.setFont(FONT);input.setForeground(UiTheme.INK);input.setBackground(Color.WHITE);input.setOpaque(true);
        if(input instanceof JComboBox<?> combo)styleCombo(combo);
        if(input instanceof JSpinner spinner){
            spinner.setUI(new BasicSpinnerUI(){
                /** Keeps native increment actions on flat buttons. 中文：平面按钮保留原有递增动作。 */
                @Override protected Component createNextButton(){JButton button=arrow(SwingConstants.NORTH);installNextButtonListeners(button);return button;}
                /** Keeps native decrement actions on flat buttons. 中文：平面按钮保留原有递减动作。 */
                @Override protected Component createPreviousButton(){JButton button=arrow(SwingConstants.SOUTH);installPreviousButtonListeners(button);return button;}
            });
            spinner.getEditor().setBorder(BorderFactory.createEmptyBorder());
            for(Component child:spinner.getEditor().getComponents())if(child instanceof JTextComponent text)styleText(text);
        }
        if(input instanceof JTextComponent text)styleText(text);
        if(input instanceof JScrollPane scroll){scroll.getViewport().setBackground(Color.WHITE);scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);if(scroll.getViewport().getView() instanceof JTextComponent text){styleText(text);text.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));}}
        input.setBorder(BorderFactory.createCompoundBorder(new Outline(),BorderFactory.createEmptyBorder(0,input instanceof JScrollPane?0:8,0,0)));
        observeFocus(input,input);
        input.addPropertyChangeListener("enabled",event->{input.setBackground(input.isEnabled()?Color.WHITE:DISABLED);input.repaint();});
    }
    /** Uses the same typography and padding for text editors. 中文：统一文字编辑器的字体、底色和留白。 */
    private static void styleText(JTextComponent text){text.setFont(FONT);text.setForeground(UiTheme.INK);text.setBackground(Color.WHITE);text.setCaretColor(UiTheme.INK);text.setDisabledTextColor(UiTheme.MUTED);text.setBorder(BorderFactory.createEmptyBorder(0,0,0,8));}
    /** Preserves each combo's business renderer with a uniform visual shell. 中文：保留业务选项渲染规则，统一外观。 */
    private static <T>void styleCombo(JComboBox<T> combo){
        var original=combo.getRenderer();
        combo.setUI(new BasicComboBoxUI(){
            /** Replaces platform-dependent gradient arrows. 中文：替换依赖系统外观的渐变箭头。 */
            @Override protected JButton createArrowButton(){return arrow(SwingConstants.SOUTH);}
            /** Paints the selected field with the same white surface as text inputs. 中文：选中项底色与文本框一致。 */
            @Override public void paintCurrentValueBackground(Graphics g,Rectangle bounds,boolean focus){g.setColor(comboBox.isEnabled()?Color.WHITE:DISABLED);g.fillRect(bounds.x,bounds.y,bounds.width,bounds.height);}
        });
        combo.setRenderer((list,value,index,selected,focus)->{
            Component rendered=original==null?new DefaultListCellRenderer().getListCellRendererComponent(list,value,index,selected,focus):original.getListCellRendererComponent(list,value,index,selected,focus);
            rendered.setFont(FONT);rendered.setForeground(combo.isEnabled()?UiTheme.INK:UiTheme.MUTED);
            rendered.setBackground(!combo.isEnabled()?DISABLED:index>=0&&selected?UiTheme.BLUE_SOFT:Color.WHITE);
            return rendered;
        });
    }
    /** Creates a native arrow without a platform gradient. 中文：创建无系统渐变的原生箭头按钮。 */
    private static JButton arrow(int direction){var button=new BasicArrowButton(direction,Color.WHITE,Color.WHITE,UiTheme.INK,Color.WHITE);button.setBorder(BorderFactory.createMatteBorder(0,1,0,0,UiTheme.LINE));button.setFocusable(false);button.setPreferredSize(new Dimension(24,16));return button;}
    /** Repaints the enclosing outline when an editor gains or loses focus. 中文：内部编辑器焦点变化时重绘外边框。 */
    private static void observeFocus(Component component,JComponent owner){component.addFocusListener(new FocusAdapter(){/** Shows the active outline. 中文：显示聚焦边框。 */@Override public void focusGained(FocusEvent e){owner.repaint();}/** Clears the active outline. 中文：恢复普通边框。 */@Override public void focusLost(FocusEvent e){owner.repaint();}});if(component instanceof Container container)for(Component child:container.getComponents())observeFocus(child,owner);}
    /** Focus-aware outline for the complete input, including spinner editors. 中文：包含数字编辑器的完整输入框焦点边框。 */
    private static final class Outline extends AbstractBorder {
        /** Reserves a stable one-pixel outline. 中文：固定预留一像素边框。 */
        @Override public Insets getBorderInsets(Component c){return new Insets(1,1,1,1);}
        /** Supplies insets without changing component geometry on focus. 中文：聚焦时不改变控件几何。 */
        @Override public Insets getBorderInsets(Component c,Insets insets){insets.set(1,1,1,1);return insets;}
        /** Paints blue focus and a muted disabled state. 中文：绘制蓝色聚焦及弱化禁用状态。 */
        @Override public void paintBorder(Component c,Graphics g,int x,int y,int width,int height){Component focus=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();boolean active=focus==c||focus!=null&&SwingUtilities.isDescendingFrom(focus,c);g.setColor(c.isEnabled()&&active?UiTheme.BLUE:UiTheme.LINE);g.drawRect(x,y,width-1,height-1);}
    }
}

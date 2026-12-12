/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Width-aware grouped native forms; controls retain their models and listeners.
 * 中文：随宽度换行的原生分组表单，保留控件模型及监听器。 */
final class CompactForm extends JPanel {
    private final List<Group> groups = new ArrayList<>();
    /** Creates a left-aligned form. 中文：创建左对齐表单。 */
    CompactForm(String name){setName(name);setOpaque(false);setLayout(null);setAlignmentX(LEFT_ALIGNMENT);}
    /** Starts a semantic group in keyboard order. 中文：按键盘顺序添加同类参数组。 */
    Group group(String title){Group group=new Group(title);groups.add(group);add(group);return group;}
    /** Uses the current parent's usable width when Swing measures before laying out.
     * 中文：Swing 布局前测量时使用父容器可用宽度。 */
    private int availableWidth(){Container parent=getParent();return parent!=null&&parent.getWidth()>0?Math.max(1,parent.getWidth()-parent.getInsets().left-parent.getInsets().right):1000;}
    /** Computes natural height from wrapping groups. 中文：根据分组换行计算自然高度。 */
    @Override public Dimension getPreferredSize(){int height=0;for(Group group:groups)height+=group.height(availableWidth())+16;return new Dimension(600,Math.max(0,height-16));}
    /** Prevents vertical stretch inside BoxLayout. 中文：防止纵向布局拉伸表单。 */
    @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
    /** Allows narrow windows without horizontal scrolling. 中文：允许窄窗口而不引入横向滚动。 */
    @Override public Dimension getMinimumSize(){return new Dimension(0,getPreferredSize().height);}
    /** Positions each semantic group at natural height. 中文：按自然高度排列各参数组。 */
    @Override public void doLayout(){int y=0;for(Group group:groups){int height=group.height(getWidth());group.setBounds(0,y,getWidth(),height);group.doLayout();y+=height+16;}}
    /** Invalidates cached BoxLayout heights after a width change. 中文：宽度变化后重新计算父布局缓存的高度。 */
    @Override public void setBounds(int x,int y,int width,int height){boolean changed=width!=getWidth();super.setBounds(x,y,width,height);if(changed&&getParent()!=null){getParent().invalidate();revalidate();}}
    /** Chooses the agreed maximum column count. 中文：根据约定宽度确定最大列数。 */
    private static int columns(int width){return width>=1360?4:width>=1040?3:width>=620?2:1;}

    /** One parameter category, with independent wrapping. 中文：独立换行的一类参数。 */
    static final class Group extends JPanel {
        private final JLabel heading;
        private final List<Field> fields=new ArrayList<>();
        /** Creates a group heading. 中文：创建分组标题。 */
        Group(String title){setOpaque(false);setLayout(null);heading=new JLabel(title);heading.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,12));heading.setForeground(UiTheme.INK);add(heading);}
        /** Adds a normal input with an appropriate width cap. 中文：添加具有适当宽度上限的普通输入项。 */
        void field(String title,JComponent input){field(title,input,280);}
        /** Adds a wider input such as a report note. 中文：添加报告说明等需要较宽空间的输入项。 */
        void field(String title,JComponent input,int cap){Field field=new Field(title,input,cap);fields.add(field);add(field);}
        /** Measures or lays out the same rows to keep heights consistent. 中文：使用相同行规则测量与排布，保持高度一致。 */
        private int arrange(int width,boolean layout){
            int top=heading.getPreferredSize().height;int y=top+8;
            if(layout)heading.setBounds(0,0,width,top);
            if(fields.isEmpty())return top;
            int count=columns(width),cell=Math.max(1,Math.min(280,(width-(count-1)*20)/count));
            for(int first=0;first<fields.size();){
                boolean wide=fields.get(first).cap>280;int end=wide?first+1:Math.min(fields.size(),first+count);
                for(int i=first+1;i<end;i++)if(fields.get(i).cap>280){end=i;break;}
                int fieldWidth=wide?Math.min(width,cell*Math.min(2,count)+20*(Math.min(2,count)-1)):cell;
                int captionHeight=0,inputHeight=0;
                for(int i=first;i<end;i++){captionHeight=Math.max(captionHeight,fields.get(i).labelHeight(fieldWidth));inputHeight=Math.max(inputHeight,fields.get(i).inputHeight);}
                int rowHeight=captionHeight+6+inputHeight;
                if(layout)for(int i=first;i<end;i++){Field field=fields.get(i);field.captionHeight=captionHeight;field.setBounds((i-first)*(cell+20),y,fieldWidth,rowHeight);field.doLayout();}
                y+=rowHeight+12;first=end;
            }
            return y-12;
        }
        /** Returns the group height at a given width. 中文：返回指定宽度下的分组高度。 */
        int height(int width){return arrange(width,false);}
        /** Positions heading and inputs. 中文：排列标题与输入项。 */
        @Override public void doLayout(){arrange(getWidth(),true);}
    }
    /** Label above its unchanged native control. 中文：标签位于原生控件上方。 */
    private static final class Field extends JPanel {
        private final JLabel label=new JLabel();
        private final JComponent input;
        private final String title;
        private final int cap,inputHeight;
        private int captionHeight;
        /** Links the visible label and accessibility name to the input. 中文：关联可见标签、辅助名称及输入控件。 */
        Field(String title,JComponent input,int cap){this.title=title;this.input=input;this.cap=cap;inputHeight=input instanceof JScrollPane?112:FormInputStyle.HEIGHT;FormInputStyle.apply(input);setOpaque(false);setLayout(null);label.setFont(new Font(UiTheme.FONT_FAMILY,Font.BOLD,11));label.setForeground(UiTheme.MUTED);label.setToolTipText(title);label.setLabelFor(input);input.getAccessibleContext().setAccessibleName(title);if(input.getToolTipText()==null)input.setToolTipText(title);if(input instanceof JComboBox<?> combo)selectionTip(combo);add(label);add(input);}
        /** Keeps the complete rendered selection available even when clipped. 中文：选项显示被截短时仍可悬停查看完整名称。 */
        private static <T>void selectionTip(JComboBox<T> combo){Runnable update=()->{var renderer=combo.getRenderer();Component rendered=renderer==null?null:renderer.getListCellRendererComponent(new JList<T>(),combo.getItemAt(combo.getSelectedIndex()<0?0:combo.getSelectedIndex()),-1,false,false);combo.setToolTipText(rendered instanceof JLabel label?label.getText():String.valueOf(combo.getSelectedItem()));};if(combo.getItemCount()>0)update.run();combo.addItemListener(event->{if(event.getStateChange()==java.awt.event.ItemEvent.SELECTED)update.run();});}
        /** Wraps labels using actual font measurements and escaped text. 中文：按实际字体测量换行并转义标签文字。 */
        private int labelHeight(int width){FontMetrics metrics=label.getFontMetrics(label.getFont());StringBuilder html=new StringBuilder("<html>");StringBuilder line=new StringBuilder();int lines=1;for(char c:title.toCharArray()){if(line.length()>0&&metrics.stringWidth(line.toString()+c)>width){html.append(escape(line.toString())).append("<br>");line.setLength(0);lines++;}line.append(c);}label.setText(html.append(escape(line.toString())).append("</html>").toString());return metrics.getHeight()*lines;}
        /** Escapes business names before Swing HTML rendering. 中文：Swing HTML 渲染前转义业务名称。 */
        private static String escape(String value){return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}
        /** Aligns controls under the tallest caption in their row. 中文：按同行最高标签统一对齐输入框。 */
        @Override public void doLayout(){labelHeight(Math.max(1,getWidth()));label.setBounds(0,0,getWidth(),captionHeight);input.setBounds(0,captionHeight+6,getWidth(),inputHeight);}
    }
    /** Content-height card whose height adapts as its form wraps. 中文：随表单换行调整自然高度的卡片。 */
    static final class Card extends JPanel {
        /** Reuses the existing card styling and vertical order. 中文：复用既有卡片样式及纵向顺序。 */
        Card(){setOpaque(true);setBackground(UiTheme.SURFACE);setBorder(UiTheme.cardBorder(16,18,16,18));setAlignmentX(LEFT_ALIGNMENT);setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));}
        /** Caps expansion at current content height. 中文：将伸展上限设为当前内容高度。 */
        @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
    }
}

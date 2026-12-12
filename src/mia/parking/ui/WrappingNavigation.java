/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.*;

/** Full-label navigation with compact, balanced rows and no scrolling.
 * 中文：完整名称导航，紧凑均衡换行且不使用滚动容器。 */
final class WrappingNavigation extends JPanel {
    private static final int ROW_HEIGHT=44,ROW_GAP=4;
    /** Creates the navigation surface. 中文：创建导航背景及边距。 */
    WrappingNavigation(){setName("header.navigation");setLayout(null);setBackground(UiTheme.SURFACE);setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,UiTheme.LINE),BorderFactory.createEmptyBorder(0,16,0,16)));}
    /** Adds existing module buttons in their original order. 中文：按原顺序加入既有模块按钮。 */
    void addModule(JButton button,int group){button.putClientProperty("navigation.group",group);add(button);}
    /** Measures actual button text rather than assigning equal group widths. 中文：按按钮实际文字测量，不对整组强制等宽。 */
    private int rowWidth(int start,int end){int width=0;for(int i=start;i<end;i++){if(i>start)width+=gap(i);width+=getComponent(i).getPreferredSize().width;}return width;}
    /** Separates groups only between buttons on the same row. 中文：只在同行相邻模块之间保留分组间距。 */
    private int gap(int index){var current=(JComponent)getComponent(index);var previous=(JComponent)getComponent(index-1);return current.getClientProperty("navigation.group").equals(previous.getClientProperty("navigation.group"))?4:16;}
    /** Finds the minimum row count, then balances unused width without changing order.
     * 中文：先使用最少行数，再均衡留白，始终保留模块顺序。 */
    private List<Integer> breaks(int width){
        int count=getComponentCount();var result=new ArrayList<Integer>();if(count==0)return result;
        int[] rows=new int[count+1];Arrays.fill(rows,count+1);rows[count]=0;
        for(int first=count-1;first>=0;first--)for(int end=first+1;end<=count;end++){if(rowWidth(first,end)>width&&end>first+1)break;rows[first]=Math.min(rows[first],1+rows[end]);}
        double[][] cost=new double[count+1][rows[0]+1];int[][] next=new int[count+1][rows[0]+1];for(double[] line:cost)Arrays.fill(line,Double.POSITIVE_INFINITY);cost[count][0]=0;
        for(int remaining=1;remaining<=rows[0];remaining++)for(int first=count-1;first>=0;first--)for(int end=first+1;end<=count;end++){
            int used=rowWidth(first,end);if(used>width&&end>first+1)break;
            double candidate=Math.pow(width-used,2)+cost[end][remaining-1];if(candidate<cost[first][remaining]){cost[first][remaining]=candidate;next[first][remaining]=end;}
        }
        for(int first=0,remaining=rows[0];first<count;remaining--){int end=next[first][remaining];result.add(end);first=end;}
        return result;
    }
    /** Uses an already sized ancestor while the header is first measured. 中文：首次测量时使用已确定尺寸的父容器。 */
    private int availableWidth(){for(Container parent=getParent();parent!=null;parent=parent.getParent())if(parent.getWidth()>0)return Math.max(1,parent.getWidth()-getInsets().left-getInsets().right);return 1200;}
    /** Lets the header reserve exactly the needed number of rows. 中文：让顶部区域为实际行数预留高度。 */
    @Override public Dimension getPreferredSize(){int rows=breaks(availableWidth()).size();return new Dimension(0,rows*ROW_HEIGHT+Math.max(0,rows-1)*ROW_GAP+getInsets().top+getInsets().bottom);}
    /** Removes the old fixed minimum navigation width. 中文：移除原有导航最小宽度限制。 */
    @Override public Dimension getMinimumSize(){return new Dimension(0,getPreferredSize().height);}
    /** Reflows the existing controls without rebuilding them or changing focus. 中文：只重排原有控件，不重建或改变焦点。 */
    @Override public void doLayout(){
        int width=Math.max(1,getWidth()-getInsets().left-getInsets().right),first=0,y=getInsets().top;
        for(int end:breaks(width)){
            int x=getInsets().left,count=end-first,extra=Math.max(0,width-rowWidth(first,end));
            for(int i=first;i<end;i++){
                if(i>first)x+=gap(i);
                Component button=getComponent(i);
                int buttonWidth=Math.min(width,button.getPreferredSize().width+extra/count+(i-first<extra%count?1:0));
                button.setBounds(x,y,buttonWidth,ROW_HEIGHT);x+=buttonWidth;
            }
            first=end;y+=ROW_HEIGHT+ROW_GAP;
        }
    }
    /** Requests a new header height after resizing. 中文：宽度变化后请求重新计算顶部高度。 */
    @Override public void setBounds(int x,int y,int width,int height){boolean changed=width!=getWidth();super.setBounds(x,y,width,height);if(changed&&getParent()!=null){getParent().invalidate();revalidate();}}
    /** Draws group markers without leaving orphan separators at row starts. 中文：绘制分组提示，避免行首出现孤立分隔线。 */
    @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);graphics.setColor(UiTheme.LINE);for(int i=1;i<getComponentCount();i++){Component current=getComponent(i),previous=getComponent(i-1);if(current.getY()==previous.getY()&&gap(i)==16)graphics.drawLine(current.getX()-8,current.getY()+10,current.getX()-8,current.getY()+ROW_HEIGHT-10);}}
}

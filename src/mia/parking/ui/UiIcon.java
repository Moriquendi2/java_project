/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;

/** Reusable stroke icons drawn with JDK shapes. 中文：使用 JDK 图形绘制的统一描边图标。 */
final class UiIcon implements Icon {
    private final String kind;
    private final int size;
    /** Stores icon role and size. 中文：保存图标职责和尺寸。 */
    UiIcon(String kind, int size) { this.kind = kind; this.size = size; }
    /** Returns native icon width. 中文：返回图标宽度。 */
    @Override public int getIconWidth() { return size; }
    /** Returns native icon height. 中文：返回图标高度。 */
    @Override public int getIconHeight() { return size; }
    /** Paints one consistent outline icon. 中文：绘制风格一致的轮廓图标。 */
    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.translate(x,y); g.scale(size/24.0,size/24.0);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(component.getForeground()); g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (kind) {
            case "zoom" -> {g.drawOval(3,3,13,13);g.drawLine(14,14,21,21);g.drawLine(6,9,13,9);g.drawLine(9,6,9,13);}
            case "help" -> {g.drawOval(3,3,18,18);g.drawArc(8,6,8,8,0,180);g.drawLine(16,10,12,14);g.drawLine(12,14,12,15);g.fillOval(11,18,2,2);}
            case "home" -> {g.drawLine(2,11,12,3);g.drawLine(12,3,22,11);g.drawRect(6,11,12,10);g.drawRect(10,15,4,6);}
            case "dashboard", "spaces" -> { g.drawRect(3,3,7,7);g.drawRect(14,3,7,7);g.drawRect(3,14,7,7);g.drawRect(14,14,7,7); }
            case "vehicles" -> { g.drawRoundRect(3,9,18,10,3,3);g.drawLine(6,9,8,4);g.drawLine(8,4,17,4);g.drawLine(17,4,19,9);g.drawOval(6,16,2,2);g.drawOval(16,16,2,2); }
            case "security" -> { Path2D p=new Path2D.Double();p.moveTo(12,2);p.lineTo(21,6);p.lineTo(19,16);p.lineTo(12,22);p.lineTo(5,16);p.lineTo(3,6);p.closePath();g.draw(p);g.drawLine(12,7,12,13);g.drawOval(11,16,1,1); }
            case "devices" -> { g.drawRoundRect(3,5,18,14,3,3);g.drawOval(9,9,6,6);g.drawLine(6,3,10,3); }
            case "simulation" -> { g.drawOval(3,3,18,18);g.drawLine(12,6,12,12);g.drawLine(12,12,17,15); }
            case "logs" -> { g.drawLine(4,21,4,4);g.drawLine(4,21,21,21);g.drawLine(8,17,8,12);g.drawLine(13,17,13,8);g.drawLine(18,17,18,4); }
            case "fees" -> { g.drawRoundRect(3,5,18,14,3,3);g.drawLine(3,10,21,10);g.drawLine(7,15,11,15); }
            case "users" -> {g.drawOval(8,3,8,8);g.drawArc(4,12,16,12,0,180);}
            case "backup", "reset" -> {g.drawArc(4,3,16,16,25,310);g.drawLine(20,4,20,10);g.drawLine(20,10,14,10);}
            default -> {g.drawOval(3,3,18,18);g.drawLine(12,7,12,17);g.drawLine(7,12,17,12);}
        }
        g.dispose();
    }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;

/** Shared palette and typography for the Swing control-center shell.
 * 中文：集中定义 Swing 界面的颜色和字体样式。
 */
final class UiTheme {

    static final Color BACKGROUND = new Color(241, 245, 249);
    static final Color SURFACE = Color.WHITE;
    static final Color PAPER = new Color(248, 250, 252);
    static final Color INK = new Color(23, 43, 69);
    static final Color MUTED = new Color(115, 132, 155);
    static final Color LINE = new Color(220, 229, 239);
    static final Color BLUE = new Color(36, 104, 220);
    static final Color BLUE_SOFT = new Color(233, 241, 255);
    static final Color GREEN = new Color(21, 156, 113);
    static final Color GREEN_SOFT = new Color(230, 248, 240);
    static final Color CYAN = new Color(18, 164, 179);
    static final Color AMBER = new Color(216, 144, 36);
    static final Color AMBER_SOFT = new Color(255, 245, 226);
    static final Color RED = new Color(211, 77, 91);
    static final Color RED_SOFT = new Color(255, 237, 240);
    static final int CARD_RADIUS = 12;

    static final String FONT_FAMILY = "Microsoft YaHei UI";
    static final Font SMALL_BOLD = new Font(FONT_FAMILY, Font.BOLD, 11);

    /** Creates a rounded line border with consistent content padding. 中文：创建统一圆角和内边距的卡片边框。 */
    static Border cardBorder(int top, int left, int bottom, int right) {
        return BorderFactory.createCompoundBorder(new RoundedLineBorder(LINE, CARD_RADIUS),
                BorderFactory.createEmptyBorder(top, left, bottom, right));
    }

    /** Draws a one-pixel rounded outline for Swing cards. 中文：绘制 Swing 卡片的圆角描边。 */
    private static final class RoundedLineBorder extends AbstractBorder {
        private final Color color;
        private final int radius;

        /** Stores the border color and corner radius. 中文：保存边框颜色和圆角大小。 */
        private RoundedLineBorder(Color color, int radius) {
            this.color = color;
            this.radius = radius;
        }

        /** Paints the rounded outline without changing the component's layout. 中文：绘制圆角边框且不影响组件布局。 */
        @Override
        public void paintBorder(java.awt.Component component, Graphics graphics,
                                int x, int y, int width, int height) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color);
            g.draw(new RoundRectangle2D.Float(x, y, width - 1, height - 1, radius, radius));
            g.dispose();
        }
    }

    /**
     * 中文：阻止创建主题常量工具类的实例。
     */
    private UiTheme() {
    }
}

/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JButton;

/** Small native rounded button matching the reference control style. 中文：与参考控件风格一致的原生圆角按钮。 */
final class UiButton extends JButton {
    /** Configures native keyboard behaviour and custom painting. 中文：保留原生键盘行为并配置自绘外观。 */
    UiButton(String text) {
        super(text);
        setFont(UiTheme.SMALL_BOLD);
        setBackground(Color.WHITE);
        setForeground(UiTheme.INK);
        setBorder(UiTheme.cardBorder(7, 12, 7, 12));
        setOpaque(false);
        setContentAreaFilled(false);
        setRolloverEnabled(true);
    }
    /** Paints hover, pressed and disabled states consistently. 中文：统一绘制悬停、按下和禁用状态。 */
    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color color = getBackground();
        if (isEnabled() && getModel().isRollover()) color = mix(color, UiTheme.BLUE_SOFT, .35);
        if (isEnabled() && getModel().isPressed()) color = mix(color, UiTheme.BLUE_SOFT, .6);
        g.setColor(color);
        int radius = Boolean.TRUE.equals(getClientProperty("navigation")) ? 0 : 12;
        g.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
        g.dispose();
        super.paintComponent(graphics);
    }
    /** Blends two palette colours for interaction feedback. 中文：混合主题颜色表达交互反馈。 */
    private static Color mix(Color a, Color b, double ratio) {
        return new Color((int)(a.getRed()*(1-ratio)+b.getRed()*ratio), (int)(a.getGreen()*(1-ratio)+b.getGreen()*ratio),
                (int)(a.getBlue()*(1-ratio)+b.getBlue()*ratio));
    }
}

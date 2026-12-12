/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.*;
import javax.swing.*;

/** Editable report notes and selectable, wrapped report display. 中文：可编辑报告说明及可选取的折行报告显示。 */
final class ReportTextArea extends JTextArea {
    /** Preserves the complete note including newlines. 中文：保留包含换行的完整说明。 */
    ReportTextArea(String text,boolean editable){super(text,4,0);setEditable(editable);setLineWrap(true);setWrapStyleWord(true);setFont(FormInputStyle.FONT);setForeground(editable?UiTheme.INK:UiTheme.MUTED);setBackground(Color.WHITE);setBorder(BorderFactory.createEmptyBorder());setAlignmentX(LEFT_ALIGNMENT);setFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,java.util.Set.of(java.awt.AWTKeyStroke.getAWTKeyStroke(java.awt.event.KeyEvent.VK_TAB,0)));setFocusTraversalKeys(java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,java.util.Set.of(java.awt.AWTKeyStroke.getAWTKeyStroke(java.awt.event.KeyEvent.VK_TAB,java.awt.event.InputEvent.SHIFT_DOWN_MASK)));if(!editable)setRows(0);}
    /** Measures read-only content at its actual available width. 中文：根据实际可用宽度测量只读内容高度。 */
    @Override public Dimension getPreferredSize(){if(isEditable())return super.getPreferredSize();int width=getParent()!=null&&getParent().getWidth()>0?getParent().getWidth():600;super.setBounds(getX(),getY(),width,Short.MAX_VALUE);Dimension size=super.getPreferredSize();return new Dimension(0,size.height);}
    /** Keeps display paragraphs at content height. 中文：显示段落保持内容高度。 */
    @Override public Dimension getMaximumSize(){return isEditable()?super.getMaximumSize():new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
    /** Revalidates a paragraph after wrapping width changes. 中文：折行宽度变化后重新布局段落。 */
    @Override public void setBounds(int x,int y,int width,int height){boolean changed=width!=getWidth();super.setBounds(x,y,width,height);if(changed&&!isEditable()&&getParent()!=null){getParent().invalidate();revalidate();}}
    /** Validates against the existing database character capacity without truncation.
     * 中文：按现有数据库字符容量校验，不自动截断。 */
    static String error(String text,UiLanguage language){if(text.isBlank())return UiText.text(language,"patrol.noteRequired");if(text.codePointCount(0,text.length())>1000)return language==UiLanguage.CHINESE?"现场说明最多允许 1000 个字符，请缩短后再提交。":"Report notes must contain at most 1000 characters. Shorten the note before submitting.";return null;}
}

/*
 * Digital Modern — floating touch-friendly action pill for tablet/touchscreen mode.
 */
package de.neemann.digital.gui.modern;

import de.neemann.digital.gui.components.CircuitComponent;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

/**
 * Compact floating action pill shown at the bottom-right of the canvas when
 * {@link ModernUI#isTouchMode()} is active, giving tablet and touchscreen users
 * finger-sized controls for Zoom, Fit, Rotate, Delete, and Escape/Cancel
 * without requiring a physical keyboard.
 */
public final class TouchOverlayBar extends JPanel {
    private final CircuitComponent circuitComponent;
    private final JButton deleteButton;

    public TouchOverlayBar(CircuitComponent circuitComponent) {
        this.circuitComponent = circuitComponent;
        setLayout(new FlowLayout(FlowLayout.CENTER, 4, 4));
        setOpaque(false);
        setBorder(new EmptyBorder(4, 6, 4, 6));

        add(makeButton("zoom-out", ModernUI.words("缩小", "Zoom Out"),
                e -> circuitComponent.scaleCircuit(0.85)));
        add(makeButton("zoom-in", ModernUI.words("放大", "Zoom In"),
                e -> circuitComponent.scaleCircuit(1.0 / 0.85)));
        add(makeButton("maximize-2", ModernUI.words("适应画布", "Fit to Window"),
                e -> circuitComponent.fitCircuit()));
        add(makeDivider());
        add(makeButton("rotate-cw", ModernUI.words("旋转 (R)", "Rotate (R)"), e -> {
            Action a = circuitComponent.getRotateAction();
            if (a != null && a.isEnabled()) {
                a.actionPerformed(new ActionEvent(circuitComponent, ActionEvent.ACTION_PERFORMED, "touchRotate"));
            } else {
                circuitComponent.dispatchEvent(new KeyEvent(
                        circuitComponent, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        0, KeyEvent.VK_R, 'r'));
                circuitComponent.dispatchEvent(new KeyEvent(
                        circuitComponent, KeyEvent.KEY_TYPED, System.currentTimeMillis(),
                        0, KeyEvent.VK_UNDEFINED, 'r'));
            }
        }));
        deleteButton = makeButton("trash-2", ModernUI.words("删除", "Delete"), e -> {
            Action a = circuitComponent.getDeleteAction();
            if (a != null && a.isEnabled()) {
                a.actionPerformed(new ActionEvent(circuitComponent, ActionEvent.ACTION_PERFORMED, "touchDelete"));
            }
        });
        add(deleteButton);
        add(makeButton("x", ModernUI.words("取消连线/放置 (Esc)", "Cancel Wire / Place (Esc)"), e -> {
            Action esc = circuitComponent.getActionMap().get("escapeAction");
            if (esc != null) {
                esc.actionPerformed(new ActionEvent(circuitComponent, ActionEvent.ACTION_PERFORMED, "touchEsc"));
            } else {
                circuitComponent.dispatchEvent(new KeyEvent(
                        circuitComponent, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
            }
        }));

        updateDeleteState();
        circuitComponent.addSelectionListener(this::updateDeleteState);

        setVisible(ModernUI.isTouchMode());
        ModernUI.addTouchModeListener(() -> {
            setVisible(ModernUI.isTouchMode());
            Container p = getParent();
            if (p != null) {
                p.revalidate();
                p.repaint();
            }
        });
    }

    /**
     * The delete button only works with a selection. Without this the button
     * stays enabled and silently does nothing when nothing is selected, which
     * is confusing on a touch screen where there is no keyboard to press.
     */
    private void updateDeleteState() {
        Action a = circuitComponent.getDeleteAction();
        boolean enabled = a != null && a.isEnabled() && circuitComponent.hasSelection();
        deleteButton.setEnabled(enabled);
        deleteButton.setToolTipText(enabled
                ? ModernUI.words("删除", "Delete")
                : ModernUI.words("删除（请先选中元素）", "Delete (select an element first)"));
    }

    private static JButton makeButton(String iconName, String tooltip, java.awt.event.ActionListener listener) {
        JButton b = new JButton(ModernUI.icon(iconName));
        b.setToolTipText(tooltip);
        b.getAccessibleContext().setAccessibleName(tooltip);
        b.setFocusable(false);
        b.setPreferredSize(new Dimension(42, 40));
        b.setMinimumSize(new Dimension(42, 40));
        b.setBorder(new EmptyBorder(8, 9, 8, 9));
        b.setContentAreaFilled(false);
        b.setOpaque(false);
        b.addActionListener(listener);
        return b;
    }

    private static JComponent makeDivider() {
        JComponent sep = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(ModernUI.borderColor());
                g.fillRect(getWidth() / 2, 6, 1, Math.max(0, getHeight() - 12));
            }

            @Override
            public boolean contains(int x, int y) {
                return false; // purely decorative, must not swallow clicks
            }
        };
        sep.setPreferredSize(new Dimension(7, 36));
        sep.setOpaque(false);
        return sep;
    }

    /**
     * The pill is drawn as a rounded rectangle, but its bounding box is a plain
     * rectangle. Without this override the transparent gaps between the buttons
     * would swallow the clicks meant for the circuit underneath, which matters
     * on a touch screen where there is no pointer to aim with.
     */
    @Override
    public boolean contains(int x, int y) {
        for (Component c : getComponents()) {
            if (c instanceof AbstractButton && c.contains(x - c.getX(), y - c.getY()))
                return true;
        }
        return false;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        ModernUI.applyQualityRenderingHints(g2);
        int w = getWidth();
        int h = getHeight();
        Color bg = ModernUI.isDarkAppearance()
                ? new Color(36, 36, 40, 232)
                : new Color(255, 255, 255, 238);
        g2.setColor(bg);
        g2.fillRoundRect(1, 1, w - 2, h - 2, 16, 16);
        g2.setColor(ModernUI.borderColor());
        g2.drawRoundRect(1, 1, w - 3, h - 3, 16, 16);
        g2.dispose();
        super.paintComponent(g);
    }
}

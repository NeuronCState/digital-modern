/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.modern;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Sleek horizontal tab bar for multi-circuit workspace editing inside a single window.
 */
public final class CircuitTabBar extends JPanel {
    public interface TabInfo {
        String getTitle();
        boolean isModified();
        String getToolTip();
    }

    private final JPanel tabsContainer;
    private final IntConsumer onSelect;
    private final IntConsumer onClose;
    private final Runnable onNewTab;
    private List<? extends TabInfo> lastTabs;
    private int lastActiveIndex;

    public CircuitTabBar(IntConsumer onSelect, IntConsumer onClose, Runnable onNewTab) {
        super(new BorderLayout());
        this.onSelect = onSelect;
        this.onClose = onClose;
        this.onNewTab = onNewTab;

        putClientProperty("modern.toolbarPanel", true);
        setBackground(ModernUI.toolbarColor());
        setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ModernUI.borderColor()));

        tabsContainer = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        tabsContainer.setOpaque(false);
        tabsContainer.setBorder(new EmptyBorder(0, 8, 0, 4));

        JScrollPane scroll = new JScrollPane(tabsContainer,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        add(scroll, BorderLayout.CENTER);

        JButton addBtn = new JButton(ModernUI.icon("plus", 16));
        addBtn.setToolTipText(ModernUI.words(
                "新建标签页 (" + ModernUI.shortcutHint("T") + ")",
                "New Tab (" + ModernUI.shortcutHint("T") + ")"));
        addBtn.setFocusable(false);
        addBtn.setContentAreaFilled(false);
        addBtn.setBorder(new EmptyBorder(4, 10, 4, 10));
        addBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addBtn.addActionListener(e -> {
            if (this.onNewTab != null) this.onNewTab.run();
        });
        add(addBtn, BorderLayout.EAST);
        ModernUI.addTouchModeListener(() -> {
            int p = ModernUI.isTouchMode() ? 8 : 4;
            addBtn.setBorder(new EmptyBorder(p, 12, p, 12));
            if (lastTabs != null) setTabs(lastTabs, lastActiveIndex);
        });
    }

    public void setTabs(List<? extends TabInfo> tabs, int activeIndex) {
        this.lastTabs = tabs;
        this.lastActiveIndex = activeIndex;
        tabsContainer.removeAll();
        boolean showClose = tabs.size() > 1;
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            TabInfo info = tabs.get(i);
            boolean active = (i == activeIndex);
            tabsContainer.add(createTabChip(info, idx, active, showClose));
        }
        setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ModernUI.borderColor()));
        setBackground(ModernUI.toolbarColor());
        tabsContainer.revalidate();
        tabsContainer.repaint();
        revalidate();
        repaint();
    }

    private JPanel createTabChip(TabInfo info, int index, boolean active, boolean showClose) {
        JPanel chip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3)) {
            private boolean hovered;
            {
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
                    @Override public void mousePressed(MouseEvent e) {
                        if (SwingUtilities.isMiddleMouseButton(e) && showClose) {
                            onClose.accept(index);
                        } else if (SwingUtilities.isLeftMouseButton(e)) {
                            onSelect.accept(index);
                        }
                    }
                });
            }

            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                ModernUI.applyQualityRenderingHints(g);
                if (active) {
                    g.setColor(ModernUI.surface());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                    g.setColor(ModernUI.borderColor());
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                } else if (hovered) {
                    g.setColor(ModernUI.sidebarHoverFill());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        boolean touch = ModernUI.isTouchMode();
        chip.setOpaque(false);
        chip.setBorder(new EmptyBorder(touch ? 6 : 2, touch ? 12 : 8, touch ? 6 : 2, showClose ? (touch ? 6 : 4) : 12));
        chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (info.getToolTip() != null) chip.setToolTipText(info.getToolTip());

        String text = (info.isModified() ? "● " : "") + info.getTitle();
        JLabel lbl = new JLabel(text);
        lbl.setFont(lbl.getFont().deriveFont(active ? Font.BOLD : Font.PLAIN, touch ? 13f : 12f));
        lbl.setForeground(active ? ModernUI.ink() : ModernUI.muted());
        chip.add(lbl);

        if (showClose) {
            JButton closeBtn = new JButton("×");
            closeBtn.setFont(closeBtn.getFont().deriveFont(Font.PLAIN, touch ? 16f : 13f));
            closeBtn.setForeground(ModernUI.muted());
            closeBtn.setFocusable(false);
            closeBtn.setOpaque(false);
            closeBtn.setContentAreaFilled(false);
            closeBtn.setBorder(new EmptyBorder(touch ? 2 : 0, touch ? 8 : 4, touch ? 2 : 0, touch ? 8 : 4));
            closeBtn.setToolTipText(ModernUI.words("关闭标签页", "Close Tab"));
            closeBtn.addActionListener(e -> onClose.accept(index));
            chip.add(closeBtn);
        }
        return chip;
    }
}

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
    private final JButton addBtn;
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

        tabsContainer = new JPanel(new FlowLayout(FlowLayout.LEFT, ModernUI.scaled(4), ModernUI.scaled(4)));
        tabsContainer.setOpaque(false);
        tabsContainer.setBorder(new EmptyBorder(0, ModernUI.scaled(8), 0, ModernUI.scaled(4)));

        JScrollPane scroll = new JScrollPane(tabsContainer,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        add(scroll, BorderLayout.CENTER);

        addBtn = new JButton(ModernUI.icon("plus", ModernUI.scaled(16)));
        addBtn.setToolTipText(ModernUI.words(
                "新建标签页 (" + ModernUI.shortcutHint("T") + ")",
                "New Tab (" + ModernUI.shortcutHint("T") + ")"));
        addBtn.setFocusable(false);
        addBtn.setForeground(ModernUI.ink());
        ModernUI.styleGhostButton(addBtn);
        applyAddButtonScale();
        addBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addBtn.addActionListener(e -> {
            if (this.onNewTab != null) this.onNewTab.run();
        });
        add(addBtn, BorderLayout.EAST);
        ModernUI.addTouchModeListener(() -> {
            tabsContainer.setLayout(new FlowLayout(FlowLayout.LEFT, ModernUI.scaled(4), ModernUI.scaled(4)));
            tabsContainer.setBorder(new EmptyBorder(0, ModernUI.scaled(8), 0, ModernUI.scaled(4)));
            applyAddButtonScale();
            if (lastTabs != null) setTabs(lastTabs, lastActiveIndex);
        });
    }

    private void applyAddButtonScale() {
        addBtn.setIcon(ModernUI.icon("plus", ModernUI.scaled(16)));
        int vPad = ModernUI.scaled(ModernUI.isTouchMode() ? 8 : 4);
        int hPad = ModernUI.scaled(ModernUI.isTouchMode() ? 12 : 10);
        addBtn.setBorder(new EmptyBorder(vPad, hPad, vPad, hPad));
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
        JPanel chip = new JPanel(new FlowLayout(FlowLayout.LEFT, ModernUI.scaled(6), ModernUI.scaled(3))) {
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
                int arc = ModernUI.scaled(10);
                if (active) {
                    g.setColor(ModernUI.surface());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                    g.setColor(ModernUI.borderColor());
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                } else if (hovered) {
                    g.setColor(ModernUI.sidebarHoverFill());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        boolean touch = ModernUI.isTouchMode();
        chip.setOpaque(false);
        chip.setBorder(new EmptyBorder(
                ModernUI.scaled(touch ? 6 : 2),
                ModernUI.scaled(touch ? 12 : 8),
                ModernUI.scaled(touch ? 6 : 2),
                ModernUI.scaled(showClose ? (touch ? 6 : 4) : 12)));
        chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (info.getToolTip() != null) chip.setToolTipText(info.getToolTip());

        String text = (info.isModified() ? "● " : "") + info.getTitle();
        JLabel lbl = new JLabel(text);
        lbl.setFont(lbl.getFont().deriveFont(active ? Font.BOLD : Font.PLAIN, ModernUI.scaledFont(touch ? 13f : 12f)));
        lbl.setForeground(active ? ModernUI.ink() : ModernUI.muted());
        chip.add(lbl);

        if (showClose) {
            JButton closeBtn = new JButton("×");
            closeBtn.setFont(closeBtn.getFont().deriveFont(Font.PLAIN, ModernUI.scaledFont(touch ? 16f : 13f)));
            closeBtn.setForeground(ModernUI.muted());
            closeBtn.setFocusable(false);
            ModernUI.styleGhostButton(closeBtn);
            closeBtn.setBorder(new EmptyBorder(
                    ModernUI.scaled(touch ? 2 : 0),
                    ModernUI.scaled(touch ? 8 : 4),
                    ModernUI.scaled(touch ? 2 : 0),
                    ModernUI.scaled(touch ? 8 : 4)));
            closeBtn.setToolTipText(ModernUI.words("关闭标签页", "Close Tab"));
            closeBtn.addActionListener(e -> onClose.accept(index));
            chip.add(closeBtn);
        }
        return chip;
    }
}

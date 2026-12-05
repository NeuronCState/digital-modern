/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.modern;

import de.neemann.digital.draw.elements.VisualElement;
import de.neemann.digital.gui.components.CircuitComponent;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Non-blocking floating find bar for locating components on the circuit canvas
 * and automatically panning the viewport to each match.
 */
public final class InlineFindBar extends JPanel {
    private final CircuitComponent circuitComponent;
    private final JTextField searchField;
    private final JLabel countLabel;
    private final JButton prevButton;
    private final JButton nextButton;
    private List<VisualElement> matches = new ArrayList<>();
    private int currentIndex = -1;

    public InlineFindBar(CircuitComponent circuitComponent) {
        super(new FlowLayout(FlowLayout.LEFT, ModernUI.scaled(6), ModernUI.scaled(4)));
        this.circuitComponent = circuitComponent;
        setOpaque(false);
        setVisible(false);
        setBorder(new EmptyBorder(ModernUI.scaled(4), ModernUI.scaled(8), ModernUI.scaled(4), ModernUI.scaled(6)));

        searchField = new JTextField(16);
        searchField.putClientProperty("JTextField.placeholderText",
                ModernUI.words("查找元件…", "Find component…"));
        searchField.putClientProperty("JTextField.leadingIcon", ModernUI.icon("search", ModernUI.scaled(16)));
        searchField.putClientProperty("JTextField.showClearButton", true);
        searchField.setPreferredSize(new Dimension(ModernUI.scaled(190), ModernUI.scaled(30)));

        countLabel = new JLabel("");
        countLabel.setFont(countLabel.getFont().deriveFont(ModernUI.scaledFont(11f)));
        countLabel.putClientProperty("modern.muted", true);
        countLabel.putClientProperty("modern.fontBase", 11f);
        countLabel.setForeground(ModernUI.muted());
        countLabel.setPreferredSize(new Dimension(ModernUI.scaled(46), ModernUI.scaled(26)));
        countLabel.setHorizontalAlignment(SwingConstants.CENTER);

        prevButton = makeMiniButton("chevron-up", ModernUI.words("上一个 (Shift+Enter)", "Previous (Shift+Enter)"));
        nextButton = makeMiniButton("chevron-down", ModernUI.words("下一个 (Enter)", "Next (Enter)"));
        JButton closeButton = makeMiniButton("x", ModernUI.words("关闭 (Esc)", "Close (Esc)"));

        prevButton.addActionListener(e -> step(-1));
        nextButton.addActionListener(e -> step(1));
        closeButton.addActionListener(e -> closeBar());

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { performSearch(); }
            @Override public void removeUpdate(DocumentEvent e) { performSearch(); }
            @Override public void changedUpdate(DocumentEvent e) { performSearch(); }
        });

        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "findNext");
        searchField.getActionMap().put("findNext", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { step(1); }
        });
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), "findPrev");
        searchField.getActionMap().put("findPrev", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { step(-1); }
        });
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeFind");
        searchField.getActionMap().put("closeFind", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { closeBar(); }
        });

        add(searchField);
        add(countLabel);
        add(prevButton);
        add(nextButton);
        add(closeButton);

        ModernUI.addTouchModeListener(() -> {
            setLayout(new FlowLayout(FlowLayout.LEFT, ModernUI.scaled(6), ModernUI.scaled(4)));
            setBorder(new EmptyBorder(ModernUI.scaled(4), ModernUI.scaled(8), ModernUI.scaled(4), ModernUI.scaled(6)));
            searchField.putClientProperty("JTextField.leadingIcon", ModernUI.icon("search", ModernUI.scaled(16)));
            searchField.setPreferredSize(new Dimension(ModernUI.scaled(190), ModernUI.scaled(30)));
            countLabel.setFont(countLabel.getFont().deriveFont(ModernUI.scaledFont(11f)));
            countLabel.setPreferredSize(new Dimension(ModernUI.scaled(46), ModernUI.scaled(26)));
            Dimension btnSize = new Dimension(ModernUI.scaled(28), ModernUI.scaled(28));
            for (Component c : getComponents()) {
                if (c instanceof JButton b) {
                    Object iconName = b.getClientProperty("modern.iconName");
                    if (iconName instanceof String name) {
                        b.setIcon(ModernUI.icon(name, ModernUI.scaled(16)));
                    }
                    b.setPreferredSize(btnSize);
                }
            }
            revalidate();
            repaint();
        });
    }

    private static JButton makeMiniButton(String iconName, String tip) {
        JButton b = new JButton(ModernUI.icon(iconName, ModernUI.scaled(16)));
        b.putClientProperty("modern.iconName", iconName);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setMargin(new Insets(ModernUI.scaled(3), ModernUI.scaled(5), ModernUI.scaled(3), ModernUI.scaled(5)));
        b.setPreferredSize(new Dimension(ModernUI.scaled(28), ModernUI.scaled(28)));
        return b;
    }

    public void openBar() {
        setVisible(true);
        Container parent = getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
        searchField.requestFocusInWindow();
        searchField.selectAll();
        performSearch();
    }

    public void closeBar() {
        setVisible(false);
        matches.clear();
        currentIndex = -1;
        circuitComponent.removeHighLighted();
        Container parent = getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
        circuitComponent.requestFocusInWindow();
    }

    private void performSearch() {
        String query = searchField.getText().trim();
        circuitComponent.removeHighLighted();
        if (query.isEmpty()) {
            matches = new ArrayList<>();
            currentIndex = -1;
            countLabel.setText("");
            prevButton.setEnabled(false);
            nextButton.setEnabled(false);
            return;
        }
        matches = circuitComponent.getCircuit().findElements(query);
        if (matches.isEmpty()) {
            currentIndex = -1;
            countLabel.setText("0/0");
            prevButton.setEnabled(false);
            nextButton.setEnabled(false);
        } else {
            currentIndex = 0;
            prevButton.setEnabled(matches.size() > 1);
            nextButton.setEnabled(matches.size() > 1);
            focusCurrentMatch();
        }
    }

    private void step(int delta) {
        if (matches.isEmpty()) return;
        currentIndex = (currentIndex + delta + matches.size()) % matches.size();
        focusCurrentMatch();
    }

    private void focusCurrentMatch() {
        if (currentIndex < 0 || currentIndex >= matches.size()) return;
        VisualElement target = matches.get(currentIndex);
        countLabel.setText((currentIndex + 1) + "/" + matches.size());
        circuitComponent.removeHighLighted();
        circuitComponent.addHighLighted(matches);
        circuitComponent.setSelection(target);
        circuitComponent.centerOn(target);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        ModernUI.applyQualityRenderingHints(g);
        g.setColor(ModernUI.toolbarColor());
        g.fillRoundRect(1, 1, getWidth() - 2, getHeight() - 2, 14, 14);
        g.setColor(ModernUI.borderColor());
        g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 14, 14);
        g.dispose();
        super.paintComponent(graphics);
    }
}

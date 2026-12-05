/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.modern;

import de.neemann.digital.core.element.ElementAttributes;
import de.neemann.digital.core.element.ElementTypeDescription;
import de.neemann.digital.core.element.Key;
import de.neemann.digital.core.element.Keys;
import de.neemann.digital.core.element.Rotation;
import de.neemann.digital.core.io.In;
import de.neemann.digital.core.io.Out;
import de.neemann.digital.core.io.Probe;
import de.neemann.digital.core.wiring.Clock;
import de.neemann.digital.draw.elements.Circuit;
import de.neemann.digital.draw.elements.VisualElement;
import de.neemann.digital.draw.library.ElementLibrary;
import de.neemann.digital.draw.library.ElementNotFoundException;
import de.neemann.digital.gui.components.CircuitComponent;
import de.neemann.digital.gui.components.modification.ModifyAttribute;
import de.neemann.digital.lang.Lang;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Live, non-blocking right-hand property inspector panel.
 * Displays editable common attributes for the currently selected component
 * (applying changes immediately as undoable modifications), or summary actions
 * for multi-selection / empty selection.
 */
public final class ModernInspectorPanel extends JPanel {
    private static final int MAX_INLINE_FIELDS = 10;

    private final CircuitComponent circuitComponent;
    private final ElementLibrary library;
    private final JLabel headerTitle;
    private final JLabel headerSubtitle;
    private final JPanel formBody;
    private boolean updating;

    public ModernInspectorPanel(CircuitComponent circuitComponent, ElementLibrary library) {
        super(new BorderLayout(0, ModernUI.scaled(10)));
        this.circuitComponent = circuitComponent;
        this.library = library;
        setPreferredSize(new Dimension(ModernUI.scaled(256), 500));
        setMinimumSize(new Dimension(0, 0));
        setBorder(new EmptyBorder(ModernUI.scaled(16), ModernUI.scaled(14), ModernUI.scaled(14), ModernUI.scaled(14)));
        putClientProperty("modern.surfacePanel", true);
        setBackground(ModernUI.surface());

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setOpaque(false);

        headerTitle = new JLabel(ModernUI.words("属性检查器", "Inspector"));
        headerTitle.setFont(headerTitle.getFont().deriveFont(Font.BOLD, ModernUI.scaledFont(14f)));
        headerTitle.putClientProperty("modern.brand", true);
        headerTitle.putClientProperty("modern.fontBase", 14f);
        headerTitle.setForeground(ModernUI.ink());
        headerTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        headerSubtitle = new JLabel(ModernUI.words("未选中元件", "No selection"));
        headerSubtitle.setFont(headerSubtitle.getFont().deriveFont(ModernUI.scaledFont(11f)));
        headerSubtitle.putClientProperty("modern.muted", true);
        headerSubtitle.putClientProperty("modern.fontBase", 11f);
        headerSubtitle.setForeground(ModernUI.muted());
        headerSubtitle.setBorder(new EmptyBorder(ModernUI.scaled(3), 0, 0, 0));
        headerSubtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        header.add(headerTitle);
        header.add(headerSubtitle);
        add(header, BorderLayout.NORTH);

        formBody = new ScrollableBodyPanel();
        formBody.setLayout(new BoxLayout(formBody, BoxLayout.Y_AXIS));
        formBody.setOpaque(false);

        JScrollPane scroll = new JScrollPane(formBody);
        scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll, BorderLayout.CENTER);

        circuitComponent.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (updating || !isVisible()) return;
            Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (focusOwner != null && SwingUtilities.isDescendingFrom(focusOwner, this)) return;
            refresh();
        }));

        ModernUI.addTouchModeListener(() -> {
            setPreferredSize(new Dimension(ModernUI.scaled(256), 500));
            setBorder(new EmptyBorder(ModernUI.scaled(16), ModernUI.scaled(14), ModernUI.scaled(14), ModernUI.scaled(14)));
            headerTitle.setFont(headerTitle.getFont().deriveFont(Font.BOLD, ModernUI.scaledFont(14f)));
            headerSubtitle.setFont(headerSubtitle.getFont().deriveFont(ModernUI.scaledFont(11f)));
            headerSubtitle.setBorder(new EmptyBorder(ModernUI.scaled(3), 0, 0, 0));
            refresh();
        });

        refresh();
    }

    public void refresh() {
        if (updating) return;
        updating = true;
        try {
            formBody.removeAll();
            Collection<VisualElement> selected = circuitComponent.getSelectedElements();
            int wireCount = circuitComponent.getSelectedWires().size();

            if (selected.size() == 1 && wireCount == 0) {
                buildSingleElementView(selected.iterator().next());
            } else if (!selected.isEmpty() || wireCount > 0) {
                buildMultiSelectionView(selected, wireCount);
            } else {
                buildCircuitOverview();
            }

            formBody.add(Box.createVerticalGlue());
            formBody.revalidate();
            formBody.repaint();
        } finally {
            updating = false;
        }
    }

    private void buildCircuitOverview() {
        Circuit circuit = circuitComponent.getCircuit();
        headerTitle.setText(ModernUI.words("电路概览", "Circuit"));
        int elCount = circuit.getElements().size();
        int wCount = circuit.getWires().size();
        headerSubtitle.setText(ModernUI.words(
                elCount + " 个元件 · " + wCount + " 条导线",
                elCount + " components · " + wCount + " wires"));

        List<VisualElement> inputs = new ArrayList<>();
        List<VisualElement> outputs = new ArrayList<>();
        for (VisualElement ve : circuit.getElements()) {
            if (ve.equalsDescription(In.DESCRIPTION) || ve.equalsDescription(Clock.DESCRIPTION)) {
                inputs.add(ve);
            } else if (ve.equalsDescription(Out.DESCRIPTION)
                    || ve.equalsDescription(Out.LEDDESCRIPTION)
                    || ve.equalsDescription(Probe.DESCRIPTION)) {
                outputs.add(ve);
            }
        }

        int btnH = ModernUI.scaled(34);
        JButton circuitAttrBtn = new JButton(Lang.get("menu_editAttributes"));
        circuitAttrBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        circuitAttrBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, btnH));
        circuitAttrBtn.addActionListener(e -> circuitComponent.editCircuitAttributes());
        formBody.add(circuitAttrBtn);

        if (inputs.isEmpty() && outputs.isEmpty()) {
            JTextArea tip = new JTextArea(ModernUI.words(
                    "放置输入、时钟、输出或探针后，可在此快速定位并在右侧直接重命名，便于测试用例与波形图观测。",
                    "Inputs, clocks, outputs, and probes will appear here for quick selection and inline renaming."));
            tip.setEditable(false);
            tip.setFocusable(false);
            tip.setOpaque(false);
            tip.setLineWrap(true);
            tip.setWrapStyleWord(true);
            tip.setFont(headerSubtitle.getFont().deriveFont(Font.PLAIN, ModernUI.scaledFont(12f)));
            tip.setForeground(ModernUI.muted());
            tip.setAlignmentX(Component.LEFT_ALIGNMENT);
            tip.setBorder(new EmptyBorder(ModernUI.scaled(12), 0, ModernUI.scaled(8), 0));
            tip.setMaximumSize(new Dimension(Integer.MAX_VALUE, ModernUI.scaled(96)));
            formBody.add(tip);
            return;
        }

        List<JTextField> renameFields = new ArrayList<>();
        if (!inputs.isEmpty()) {
            addIoSectionHeader(ModernUI.words("输入 (" + inputs.size() + ")", "Inputs (" + inputs.size() + ")"));
            for (VisualElement ve : inputs) {
                formBody.add(createIoRow(ve, ioBadge(ve), renameFields));
            }
        }
        if (!outputs.isEmpty()) {
            addIoSectionHeader(ModernUI.words("输出 / 探针 (" + outputs.size() + ")", "Outputs (" + outputs.size() + ")"));
            for (VisualElement ve : outputs) {
                formBody.add(createIoRow(ve, ioBadge(ve), renameFields));
            }
        }
    }

    private String ioBadge(VisualElement ve) {
        String kind;
        if (ve.equalsDescription(Clock.DESCRIPTION)) {
            kind = "CLK";
        } else if (ve.equalsDescription(In.DESCRIPTION)) {
            kind = "IN";
        } else if (ve.equalsDescription(Out.LEDDESCRIPTION)) {
            kind = "LED";
        } else if (ve.equalsDescription(Probe.DESCRIPTION)) {
            kind = "PRB";
        } else {
            kind = "OUT";
        }
        int bits = ve.getElementAttributes().getBits();
        return bits > 1 ? (kind + "·" + bits) : kind;
    }

    private void addIoSectionHeader(String title) {
        JLabel lbl = new JLabel(title);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, ModernUI.scaledFont(11.5f)));
        lbl.putClientProperty("modern.muted", true);
        lbl.setForeground(ModernUI.muted());
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        lbl.setBorder(new EmptyBorder(ModernUI.scaled(14), 0, ModernUI.scaled(6), 0));
        formBody.add(lbl);
    }

    private JPanel createIoRow(VisualElement ve, String badge, List<JTextField> renameFields) {
        int rowH = ModernUI.scaled(30);
        JPanel row = new JPanel(new BorderLayout(ModernUI.scaled(6), 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(new EmptyBorder(0, 0, ModernUI.scaled(6), 0));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, rowH + ModernUI.scaled(6)));

        JButton locateBtn = new JButton(badge);
        locateBtn.setFont(locateBtn.getFont().deriveFont(Font.BOLD, ModernUI.scaledFont(10.5f)));
        locateBtn.setForeground(ModernUI.ink());
        locateBtn.setFocusable(false);
        locateBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        locateBtn.setToolTipText(ModernUI.words("点击在画布中选中并定位", "Click to select and locate on canvas"));
        ModernUI.styleGhostButton(locateBtn);
        locateBtn.setBorder(new EmptyBorder(ModernUI.scaled(4), ModernUI.scaled(6), ModernUI.scaled(4), ModernUI.scaled(6)));
        int badgeW = ModernUI.scaled(badge.length() > 4 ? 54 : 44);
        locateBtn.setPreferredSize(new Dimension(badgeW, rowH));
        locateBtn.addActionListener(e -> {
            circuitComponent.removeHighLighted();
            circuitComponent.setSelection(ve);
            circuitComponent.centerOn(ve);
            circuitComponent.requestFocusInWindow();
        });

        String currentLabel = ve.getElementAttributes().getLabel();
        JTextField nameField = new JTextField(currentLabel != null ? currentLabel : "");
        nameField.putClientProperty("JTextField.placeholderText", ModernUI.words("未命名", "Unnamed"));
        nameField.setToolTipText(ModernUI.words("编辑名称（回车跳到下一项，用于测试用例与波形图）", "Edit label (Enter moves to next, used in tests & waveforms)"));
        nameField.setPreferredSize(new Dimension(0, rowH));
        nameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, rowH));
        int myIndex = renameFields.size();
        renameFields.add(nameField);

        Runnable commit = () -> {
            if (updating || circuitComponent.isLocked()) return;
            String next = nameField.getText().trim();
            String now = ve.getElementAttributes().getLabel();
            if (!next.equals(now != null ? now : "")) {
                applyModify(new ModifyAttribute<>(ve, Keys.LABEL, next));
            }
        };

        nameField.addActionListener(e -> {
            commit.run();
            if (myIndex + 1 < renameFields.size()) {
                JTextField nextField = renameFields.get(myIndex + 1);
                nextField.requestFocusInWindow();
                nextField.selectAll();
            } else {
                circuitComponent.removeHighLighted();
                circuitComponent.graphicHasChanged();
                circuitComponent.requestFocusInWindow();
            }
        });
        nameField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                circuitComponent.removeHighLighted();
                circuitComponent.addHighLighted(Collections.singletonList(ve));
                circuitComponent.centerOn(ve);
                circuitComponent.graphicHasChanged();
            }

            @Override
            public void focusLost(FocusEvent e) {
                commit.run();
            }
        });

        row.add(locateBtn, BorderLayout.WEST);
        row.add(nameField, BorderLayout.CENTER);
        return row;
    }

    private void buildMultiSelectionView(Collection<VisualElement> elements, int wires) {
        headerTitle.setText(ModernUI.words("多项选中", "Multiple Selection"));
        headerSubtitle.setText(ModernUI.words(
                elements.size() + " 个元件 · " + wires + " 条导线",
                elements.size() + " components · " + wires + " wires"));

        int btnH = ModernUI.scaled(34);
        int gap = ModernUI.scaled(8);
        if (!elements.isEmpty()) {
            JButton groupBtn = new JButton(ModernUI.words("批量编辑属性…", "Edit Group Properties…"));
            groupBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
            groupBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, btnH));
            groupBtn.addActionListener(e -> circuitComponent.editSelectedGroup());
            formBody.add(groupBtn);
            formBody.add(Box.createVerticalStrut(gap));
        }

        JButton rotBtn = new JButton(Lang.get("menu_rotate") + " (R)");
        rotBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        rotBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, btnH));
        rotBtn.addActionListener(e -> circuitComponent.getRotateAction().actionPerformed(null));
        formBody.add(rotBtn);
        formBody.add(Box.createVerticalStrut(gap));

        JButton delBtn = new JButton(Lang.get("menu_delete"));
        delBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        delBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, btnH));
        delBtn.addActionListener(e -> circuitComponent.deleteSelection());
        formBody.add(delBtn);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void buildSingleElementView(VisualElement element) {
        ElementTypeDescription type = null;
        try {
            type = library.getElementType(element.getElementName());
        } catch (ElementNotFoundException ignored) {
            // fallback to raw element name
        }

        headerTitle.setText(type != null ? type.getTranslatedName() : element.getElementName());
        headerSubtitle.setText(element.getElementName()
                + "  (" + element.getPos().x + ", " + element.getPos().y + ")");

        ElementAttributes attrs = element.getElementAttributes();
        ArrayList<Key> keys = type != null ? type.getAttributeList() : new ArrayList<>();

        int added = 0;
        for (Key key : keys) {
            if (added >= MAX_INLINE_FIELDS) break;
            if (key.isSecondary()) continue;
            JComponent editor = createInlineEditor(element, attrs, key);
            if (editor != null) {
                addFieldRow(key.getName(), editor);
                added++;
            }
        }

        formBody.add(Box.createVerticalStrut(ModernUI.scaled(10)));
        JButton allPropsBtn = new JButton(ModernUI.words("全部属性…", "All Properties…"));
        allPropsBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        allPropsBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, ModernUI.scaled(34)));
        allPropsBtn.addActionListener(e -> circuitComponent.editElementAttributes(element));
        formBody.add(allPropsBtn);
    }

    private void addFieldRow(String labelText, JComponent editor) {
        JPanel row = new JPanel(new BorderLayout(0, ModernUI.scaled(4)));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(new EmptyBorder(0, 0, ModernUI.scaled(10), 0));

        if (!(editor instanceof JCheckBox)) {
            JLabel lbl = new JLabel(labelText);
            lbl.setFont(lbl.getFont().deriveFont(ModernUI.scaledFont(11.5f)));
            lbl.putClientProperty("modern.muted", true);
            lbl.setForeground(ModernUI.muted());
            row.add(lbl, BorderLayout.NORTH);
        }
        row.add(editor, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, ModernUI.scaled(editor instanceof JCheckBox ? 32 : 60)));
        formBody.add(row);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applyModify(ModifyAttribute mod) {
        updating = true;
        try {
            circuitComponent.modify(mod);
        } finally {
            updating = false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private JComponent createInlineEditor(VisualElement element, ElementAttributes attrs, Key key) {
        Class<?> valClass = key.getValueClass();
        Object curVal = attrs.get(key);

        if (valClass == String.class) {
            JTextField tf = new JTextField(curVal != null ? curVal.toString() : "");
            tf.setPreferredSize(new Dimension(0, ModernUI.scaled(32)));
            tf.setMaximumSize(new Dimension(Integer.MAX_VALUE, ModernUI.scaled(32)));
            Runnable commit = () -> {
                if (updating || circuitComponent.isLocked()) return;
                String next = tf.getText();
                Object now = element.getElementAttributes().get(key);
                if (!next.equals(now)) {
                    applyModify(new ModifyAttribute<>(element, key, next));
                }
            };
            tf.addActionListener(e -> {
                commit.run();
                circuitComponent.requestFocusInWindow();
            });
            tf.addFocusListener(new FocusAdapter() {
                @Override public void focusLost(FocusEvent e) { commit.run(); }
            });
            return tf;
        }

        if (valClass == Boolean.class) {
            JCheckBox cb = new JCheckBox(key.getName(), Boolean.TRUE.equals(curVal));
            cb.setOpaque(false);
            cb.addActionListener(e -> {
                if (updating || circuitComponent.isLocked()) return;
                boolean next = cb.isSelected();
                if (!Boolean.valueOf(next).equals(element.getElementAttributes().get(key))) {
                    applyModify(new ModifyAttribute<>(element, key, next));
                }
            });
            return cb;
        }

        if (valClass == Integer.class && key instanceof Key.KeyInteger ki) {
            int val = curVal instanceof Integer ? (Integer) curVal : ki.getDefault();
            int min = ki.getMin();
            int max = ki.getMax();
            val = Math.max(min, Math.min(max, val));
            JSpinner spinner = new JSpinner(new SpinnerNumberModel(val, min, max, 1));
            spinner.setPreferredSize(new Dimension(0, ModernUI.scaled(32)));
            spinner.setMaximumSize(new Dimension(Integer.MAX_VALUE, ModernUI.scaled(32)));
            spinner.addChangeListener(e -> {
                if (updating || circuitComponent.isLocked()) return;
                int next = ((Number) spinner.getValue()).intValue();
                if (!Integer.valueOf(next).equals(element.getElementAttributes().get(key))) {
                    applyModify(new ModifyAttribute<>(element, key, next));
                }
            });
            return spinner;
        }

        if (valClass == Rotation.class) {
            String[] labels = {"0°", "90°", "180°", "270°"};
            JComboBox<String> combo = new JComboBox<>(labels);
            int curRot = curVal instanceof Rotation ? ((Rotation) curVal).getRotation() & 3 : 0;
            combo.setSelectedIndex(curRot);
            combo.addActionListener(e -> {
                if (updating || circuitComponent.isLocked()) return;
                int nextRot = combo.getSelectedIndex();
                Rotation r = new Rotation(nextRot);
                if (!r.equals(element.getElementAttributes().get(key))) {
                    applyModify(new ModifyAttribute<>(element, key, r));
                }
            });
            return combo;
        }

        if (valClass.isEnum()) {
            Object[] constants = valClass.getEnumConstants();
            if (constants != null && constants.length > 0 && constants.length <= 16) {
                JComboBox<Object> combo = new JComboBox<>(constants);
                combo.setSelectedItem(curVal);
                combo.addActionListener(e -> {
                    if (updating || circuitComponent.isLocked()) return;
                    Object next = combo.getSelectedItem();
                    if (next != null && !next.equals(element.getElementAttributes().get(key))) {
                        applyModify(new ModifyAttribute<>(element, key, next));
                    }
                });
                return combo;
            }
        }

        return null;
    }

    /** Tracks the JScrollPane viewport width so buttons and inputs never clip on the right. */
    private static final class ScrollableBodyPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return ModernUI.scaled(16);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(ModernUI.scaled(48), visibleRect.height - ModernUI.scaled(16));
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}

/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
import de.neemann.digital.gui.modern.ModernUI;
import de.neemann.digital.draw.elements.Circuit;
import de.neemann.digital.draw.library.ElementLibrary;
import de.neemann.digital.draw.shapes.ShapeFactory;
import de.neemann.digital.gui.components.tree.LibraryTreeModel;
import de.neemann.digital.gui.components.tree.SelectTree;
import de.neemann.digital.gui.InsertHistory;
import de.neemann.digital.gui.components.CircuitComponent;
import de.neemann.digital.gui.TextSearchFilter;
import de.neemann.digital.testing.TestExecutor;
import de.neemann.digital.testing.TestResult;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import javax.swing.tree.TreePath;

public class ModernSmokeTest {
    public static void main(String[] args) throws Exception {
        ModernUI.install();
        Color expectedSurface = ModernUI.isDarkAppearance()
                ? new Color(0x1C1C1E) : new Color(0xF5F5F4);
        if (!expectedSurface.equals(UIManager.getColor("Panel.background")))
            throw new AssertionError("Automatic appearance palette was not installed");
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
            Graphics g = image.getGraphics();
            // Native macOS menus render icons with a null component.
            ModernUI.icon("play").paintIcon(null, g, 0, 0);
            JButton disabled = new JButton(); disabled.setEnabled(false);
            ModernUI.icon("save").paintIcon(disabled, g, 0, 0);
            g.dispose();

            JPanel dialogPage = new JPanel();
            JTextField field = new JTextField();
            JTable table = new JTable(2, 2);
            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("One", new JPanel());
            JScrollPane partialScrollPane = new JScrollPane();
            partialScrollPane.setHorizontalScrollBar(null);
            dialogPage.add(field);
            dialogPage.add(new JScrollPane(table));
            dialogPage.add(partialScrollPane);
            dialogPage.add(tabs);
            ModernUI.styleComponentTree(dialogPage);
            if (!Boolean.TRUE.equals(field.getClientProperty("JComponent.roundRect")))
                throw new AssertionError("Text editor was not modernized");
            if (table.getRowHeight() < 30 || table.getShowHorizontalLines() || table.getShowVerticalLines())
                throw new AssertionError("Table page was not modernized");
            if (tabs.getTabLayoutPolicy() != JTabbedPane.SCROLL_TAB_LAYOUT)
                throw new AssertionError("Tabbed page was not modernized");

            BufferedImage qualityImage = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
            Graphics2D qualityGraphics = qualityImage.createGraphics();
            ModernUI.applyQualityRenderingHints(qualityGraphics);
            if (qualityGraphics.getRenderingHint(RenderingHints.KEY_ANTIALIASING)
                    != RenderingHints.VALUE_ANTIALIAS_ON)
                throw new AssertionError("Quality rendering preset missing antialiasing");
            qualityGraphics.dispose();

            JPanel sidebar = new JPanel(), canvas = new JPanel();
            sidebar.setMinimumSize(new Dimension(0, 0));
            JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, canvas);
            split.setSize(1100,700); split.setDividerLocation(280);
            ModernUI.setSidebarVisible(split, false);
            if (sidebar.isVisible() || split.getDividerLocation() != 0) throw new AssertionError("Sidebar did not close");
            ModernUI.setSidebarVisible(split, true);
            if (!sidebar.isVisible() || split.getDividerLocation() != 280 || split.getRightComponent() != canvas)
                throw new AssertionError("Sidebar state or canvas identity lost");
        });
        ElementLibrary library = new ElementLibrary();
        LibraryTreeModel absent = new LibraryTreeModel(library, new TextSearchFilter("nonexistentcomponent928163"));
        if (absent.getChildCount(absent.getRoot()) != 0) throw new AssertionError("Empty search failed");
        absent.close();
        LibraryTreeModel found = new LibraryTreeModel(library, new TextSearchFilter("Xor"));
        if (found.getChildCount(found.getRoot()) == 0) throw new AssertionError("Xor search failed");
        found.close();
        LibraryTreeModel treeModel = new LibraryTreeModel(library);
        ShapeFactory shapeFactory = new ShapeFactory(library);
        CircuitComponent circuitComponent = new CircuitComponent(null, library, shapeFactory);
        SelectTree tree = new SelectTree(treeModel, circuitComponent, shapeFactory,
                new InsertHistory(new JToolBar(), library));
        tree.setSize(320, 520);
        tree.doLayout();
        TreePath branch = null;
        Rectangle branchBounds = null;
        for (int row = 0; row < tree.getRowCount(); row++) {
            TreePath path = tree.getPathForRow(row);
            if (path != null && !treeModel.isLeaf(path.getLastPathComponent())) {
                branch = path;
                branchBounds = tree.getRowBounds(row);
                break;
            }
        }
        if (branch == null || branchBounds == null) throw new AssertionError("No library folder row found");
        boolean expandedBeforeClick = tree.isExpanded(branch);
        TreePath clickedBranch = branch;
        Rectangle clickedBounds = branchBounds;
        SwingUtilities.invokeAndWait(() -> tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), 0, clickedBounds.x + 8,
                clickedBounds.y + clickedBounds.height / 2, 1, false, MouseEvent.BUTTON1)));
        SwingUtilities.invokeAndWait(() -> { });
        if (tree.isExpanded(clickedBranch) == expandedBeforeClick)
            throw new AssertionError("Library folder click did not toggle expansion");
        SwingUtilities.invokeAndWait(() -> tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), 0, tree.getWidth() - 8,
                clickedBounds.y + clickedBounds.height / 2, 2, false, MouseEvent.BUTTON1)));
        if (tree.isExpanded(clickedBranch) != expandedBeforeClick)
            throw new AssertionError("Second press of double-click did not restore expansion");
        SwingUtilities.invokeAndWait(() -> tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), 0, clickedBounds.x + clickedBounds.width / 2,
                clickedBounds.y + clickedBounds.height / 2, 3, false, MouseEvent.BUTTON1)));
        if (tree.isExpanded(clickedBranch) == expandedBeforeClick)
            throw new AssertionError("Third press of multi-click did not toggle expansion");

        // Exercise the real timer-driven disclosure animation path.
        SelectTree animatedTree = new SelectTree(treeModel, circuitComponent, shapeFactory,
                new InsertHistory(new JToolBar(), library)) {
            @Override public boolean isShowing() { return true; }
            @Override public boolean isDisplayable() { return true; }
        };
        animatedTree.setSize(320, 520);
        animatedTree.doLayout();
        TreePath animatedBranch = null;
        Rectangle animatedBounds = null;
        for (int row = 0; row < animatedTree.getRowCount(); row++) {
            TreePath path = animatedTree.getPathForRow(row);
            if (path != null && !treeModel.isLeaf(path.getLastPathComponent())) {
                animatedBranch = path;
                animatedBounds = animatedTree.getRowBounds(row);
                break;
            }
        }
        if (animatedBranch == null || animatedBounds == null)
            throw new AssertionError("No animated library folder row found");
        boolean animatedInitial = animatedTree.isExpanded(animatedBranch);
        dispatchMouseClicks(animatedTree, animatedBounds, 3);
        Thread.sleep(400);
        SwingUtilities.invokeAndWait(() -> { });
        if (animatedTree.isExpanded(animatedBranch) == animatedInitial)
            throw new AssertionError("Three rapid animated presses did not end at the toggled state");

        dispatchMouseClicks(animatedTree, animatedBounds, 2);
        Thread.sleep(400);
        SwingUtilities.invokeAndWait(() -> { });
        if (animatedTree.isExpanded(animatedBranch) == animatedInitial)
            throw new AssertionError("Two more rapid animated presses did not preserve the toggled state");

        // Verify Modern UX components (Inspector, FindBar, TabBar, AutoSave, Redo Shift+Z)
        SwingUtilities.invokeAndWait(() -> {
            de.neemann.digital.gui.modern.InlineFindBar findBar = new de.neemann.digital.gui.modern.InlineFindBar(circuitComponent);
            findBar.openBar();
            findBar.closeBar();
            de.neemann.digital.gui.modern.ModernInspectorPanel inspector = new de.neemann.digital.gui.modern.ModernInspectorPanel(circuitComponent, library);
            inspector.refresh();
            de.neemann.digital.gui.modern.CircuitTabBar tabBar = new de.neemann.digital.gui.modern.CircuitTabBar(i -> {}, i -> {}, () -> {});
            tabBar.setTabs(java.util.Collections.singletonList(new de.neemann.digital.gui.modern.CircuitTabBar.TabInfo() {
                @Override public String getTitle() { return "Test"; }
                @Override public boolean isModified() { return true; }
                @Override public String getToolTip() { return "Test.dig"; }
            }), 0);
            if (circuitComponent.getActionMap().get("modernRedoShiftZ") == null)
                throw new AssertionError("Cmd/Ctrl+Shift+Z redo binding missing");
            boolean origTouch = ModernUI.isTouchMode();
            try {
                ModernUI.setTouchMode(true);
                de.neemann.digital.gui.modern.TouchOverlayBar touchBar =
                        new de.neemann.digital.gui.modern.TouchOverlayBar(circuitComponent);
                if (!touchBar.isVisible())
                    throw new AssertionError("TouchOverlayBar should be visible in touch mode");
                ModernUI.setTouchMode(false);
                if (touchBar.isVisible())
                    throw new AssertionError("TouchOverlayBar should hide when touch mode is off");
                circuitComponent.zoomAt(100, 100, 1.15);
            } finally {
                ModernUI.setTouchMode(origTouch);
            }
        });
        de.neemann.digital.gui.modern.AutoSaveManager asm = new de.neemann.digital.gui.modern.AutoSaveManager();
        asm.saveDraft(new Circuit(), null);
        if (de.neemann.digital.gui.modern.AutoSaveManager.findRecoveryDrafts().isEmpty())
            throw new AssertionError("AutoSaveManager did not persist draft");
        asm.clearDraft();
        treeModel.close();
        int suites = 0;
        for (String name : new String[]{"FullAdder", "HalfAdder", "FullSub", "Xor1"}) {
            File file = new File("src/main/dig/combinatorial/" + name + ".dig");
            if (!file.isFile()) file = new File("examples/combinatorial/" + name + ".dig");
            library.setRootFilePath(file.getAbsoluteFile().getParentFile());
            Circuit circuit = Circuit.loadCircuit(file, new ShapeFactory(library));
            for (Circuit.TestCase tc : circuit.getTestCases()) {
                TestResult result = new TestExecutor(tc, circuit, library).execute();
                if (!result.allPassed()) throw new AssertionError("Circuit failed: " + name);
                suites++;
            }
        }
        if (suites == 0) throw new AssertionError("No circuit tests ran");
        runCanvasInteractionTests(library, shapeFactory);
        System.out.println("PASS: automatic " + (ModernUI.isDarkAppearance() ? "dark" : "light")
                + " appearance, global pages, antialiasing, native menu icons, disabled icons, sidebar state, search, "
                + suites + " circuit test suites, canvas interaction regressions");
    }

    private static void runCanvasInteractionTests(ElementLibrary library, ShapeFactory shapeFactory) throws Exception {
        final boolean macMouse = de.neemann.digital.gui.Settings.getInstance()
                .get(de.neemann.digital.core.element.Keys.SETTINGS_MAC_MOUSE);
        final int clickMod = macMouse
                ? java.awt.event.InputEvent.SHIFT_DOWN_MASK
                : java.awt.event.InputEvent.CTRL_DOWN_MASK;

        SwingUtilities.invokeAndWait(() -> {
            // 1. Null-parent & null-scrollPanel safety (Bug #10)
            CircuitComponent cc = new CircuitComponent(null, library, shapeFactory) {
                @Override public boolean hasFocus() { return true; }
            };
            cc.setSize(900, 700);
            cc.fitCircuit();

            // Build a test circuit: A(100,100), B(200,200), C(300,300), D(300,100)
            // plus W1((100,400)-(160,400)) and W2((100,440)-(160,440))
            // plus WNear passing within 10px of A's body (not on a pin).
            Circuit circuit = new Circuit();
            de.neemann.digital.draw.elements.VisualElement elemA =
                    new de.neemann.digital.draw.elements.VisualElement("And").setPos(new de.neemann.digital.draw.graphics.Vector(100, 100)).setShapeFactory(shapeFactory);
            de.neemann.digital.draw.elements.VisualElement elemB =
                    new de.neemann.digital.draw.elements.VisualElement("Or").setPos(new de.neemann.digital.draw.graphics.Vector(200, 200)).setShapeFactory(shapeFactory);
            de.neemann.digital.draw.elements.VisualElement elemC =
                    new de.neemann.digital.draw.elements.VisualElement("XOr").setPos(new de.neemann.digital.draw.graphics.Vector(300, 300)).setShapeFactory(shapeFactory);
            de.neemann.digital.draw.elements.VisualElement elemD =
                    new de.neemann.digital.draw.elements.VisualElement("NAnd").setPos(new de.neemann.digital.draw.graphics.Vector(300, 100)).setShapeFactory(shapeFactory);
            de.neemann.digital.draw.elements.Wire w1 = new de.neemann.digital.draw.elements.Wire(
                    new de.neemann.digital.draw.graphics.Vector(100, 400),
                    new de.neemann.digital.draw.graphics.Vector(160, 400));
            de.neemann.digital.draw.elements.Wire w2 = new de.neemann.digital.draw.elements.Wire(
                    new de.neemann.digital.draw.graphics.Vector(100, 440),
                    new de.neemann.digital.draw.graphics.Vector(160, 440));
            de.neemann.digital.draw.elements.Wire wNearA = new de.neemann.digital.draw.elements.Wire(
                    new de.neemann.digital.draw.graphics.Vector(120, 120),
                    new de.neemann.digital.draw.graphics.Vector(140, 120));
            circuit.add(elemA).add(elemB).add(elemC).add(elemD).add(w1).add(w2).add(wNearA);
            cc.setCircuit(circuit);
            cc.setScale(1.0f);

            java.util.function.Function<de.neemann.digital.draw.elements.VisualElement, Point> bodyCenter = ve -> {
                de.neemann.digital.draw.graphics.GraphicMinMax mm = ve.getMinMax(false);
                de.neemann.digital.draw.graphics.Vector mid = mm.getMin().add(mm.getMax()).div(2);
                return cc.transform(mid);
            };
            java.util.function.BiConsumer<Point, Integer> clickAt = (pt, mods) -> {
                long now = System.currentTimeMillis();
                cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, now, mods, pt.x, pt.y, 1, false, MouseEvent.BUTTON1));
                cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, now + 5, mods, pt.x, pt.y, 1, false, MouseEvent.BUTTON1));
            };

            // 2. Exact-set multi-select drag (Bug #1): select A and C (skip B in middle), drag A by (+40, +40)
            Point pA = bodyCenter.apply(elemA);
            Point pC = bodyCenter.apply(elemC);
            clickAt.accept(pA, 0);
            clickAt.accept(pC, clickMod);
            if (cc.getSelectedElements().size() != 2 || !cc.getSelectedElements().contains(elemA) || !cc.getSelectedElements().contains(elemC))
                throw new AssertionError("Expected A and C selected, got " + cc.getSelectedElements().size());

            long t = System.currentTimeMillis();
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t, 0, pA.x, pA.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_DRAGGED, t + 10, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, pA.x + 40, pA.y + 40, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 20, 0, pA.x + 40, pA.y + 40, 1, false, MouseEvent.BUTTON1));

            // Re-fetch live elements (UndoManager deep-copies Circuit on first modification)
            elemA = cc.getCircuit().getElements().get(0);
            elemB = cc.getCircuit().getElements().get(1);
            elemC = cc.getCircuit().getElements().get(2);
            if (!elemA.getPos().equals(new de.neemann.digital.draw.graphics.Vector(140, 140)))
                throw new AssertionError("Bug #1: elemA did not move to (140,140), got " + elemA.getPos());
            if (!elemC.getPos().equals(new de.neemann.digital.draw.graphics.Vector(340, 340)))
                throw new AssertionError("Bug #1: elemC did not move to (340,340), got " + elemC.getPos());
            if (!elemB.getPos().equals(new de.neemann.digital.draw.graphics.Vector(200, 200)))
                throw new AssertionError("Bug #1: unselected middle elemB was wrongly moved to " + elemB.getPos());
            if (!cc.getSelectedElements().contains(elemA) || !cc.getSelectedElements().contains(elemC))
                throw new AssertionError("Selection was not re-bound to live moved elements after first modification");

            // Undo / Redo clears selection & restores exact positions (Bug #1 & #8)
            cc.getUndoAction().actionPerformed(null);
            if (cc.hasSelection())
                throw new AssertionError("Bug #8: undo did not clear selection");
            if (!cc.getCircuit().getElements().get(0).getPos().equals(new de.neemann.digital.draw.graphics.Vector(100, 100)))
                throw new AssertionError("Undo did not restore elemA to (100,100)");
            cc.getRedoAction().actionPerformed(null);
            if (cc.hasSelection())
                throw new AssertionError("Bug #8: redo did not clear selection");
            if (!cc.getCircuit().getElements().get(0).getPos().equals(new de.neemann.digital.draw.graphics.Vector(140, 140)))
                throw new AssertionError("Redo did not re-move elemA to (140,140)");
            cc.getUndoAction().actionPerformed(null); // back to initial positions

            // Re-fetch live element references after undo (UndoManager deep-copies Circuit)
            elemA = cc.getCircuit().getElements().get(0);
            elemB = cc.getCircuit().getElements().get(1);
            elemC = cc.getCircuit().getElements().get(2);
            elemD = cc.getCircuit().getElements().get(3);

            // 3. Multi-select plain click narrows to single selection (Bug #4)
            pA = bodyCenter.apply(elemA);
            pC = bodyCenter.apply(elemC);
            clickAt.accept(pA, 0);
            clickAt.accept(pC, clickMod);
            if (cc.getSelectedElements().size() != 2)
                throw new AssertionError("Expected 2 selected elements before narrow click");
            clickAt.accept(pA, 0);
            if (cc.getSelectedElements().size() != 1 || !cc.getSelectedElements().contains(elemA))
                throw new AssertionError("Bug #4: plain click on one of multi-selected elements did not narrow to single selection");

            // 4. Rectangular box-select NOT locked to 1:1 square (Bug #2)
            Point boxStart = cc.transform(new de.neemann.digital.draw.graphics.Vector(60, 50));
            Point boxEnd = cc.transform(new de.neemann.digital.draw.graphics.Vector(420, 170));
            t = System.currentTimeMillis();
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t, clickMod, boxStart.x, boxStart.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_DRAGGED, t + 10, clickMod | java.awt.event.InputEvent.BUTTON1_DOWN_MASK, boxEnd.x, boxEnd.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 20, clickMod, boxEnd.x, boxEnd.y, 1, false, MouseEvent.BUTTON1));
            if (!cc.getSelectedElements().contains(elemA) || !cc.getSelectedElements().contains(elemD) || cc.getSelectedElements().contains(elemB))
                throw new AssertionError("Bug #2: wide rectangular box-select failed (selected=" + cc.getSelectedElements().size() + ")");

            // 5. Copy & Cut on persistent selection (Bug #3)
            if (!cc.getCopyAction().isEnabled() || !cc.getCutAction().isEnabled())
                throw new AssertionError("Bug #3: copy/cut actions should be enabled for persistent selection");
            try {
                java.lang.reflect.Method getSelMethod = CircuitComponent.class.getDeclaredMethod("getSelectedElements", ShapeFactory.class);
                getSelMethod.setAccessible(true);
                java.util.List<?> copied = (java.util.List<?>) getSelMethod.invoke(cc, shapeFactory);
                if (copied == null || copied.size() != 3)
                    throw new AssertionError("Bug #3: getSelectedElements should return 2 elements + 1 wire in mouseNormal, got " + copied);
            } catch (ReflectiveOperationException roe) {
                throw new AssertionError("Bug #3: failed to inspect getSelectedElements", roe);
            }
            if (!GraphicsEnvironment.isHeadless()) {
                cc.getCutAction().actionPerformed(null);
            } else {
                cc.deleteSelection();
            }
            if (cc.hasSelection())
                throw new AssertionError("Bug #3: cut/delete did not clear selection");
            if (cc.getCircuit().getElements().size() != 2)
                throw new AssertionError("Bug #3: cut/delete did not remove the 2 selected elements (remaining=" + cc.getCircuit().getElements().size() + ")");
            cc.getUndoAction().actionPerformed(null);
            elemA = cc.getCircuit().getElements().get(0);
            elemB = cc.getCircuit().getElements().get(1);
            elemC = cc.getCircuit().getElements().get(2);
            elemD = cc.getCircuit().getElements().get(3);

            // 6. Unselected element immediate drag (Bug #5) & near-wire drag (Bug #7)
            cc.clearSelection();
            Point pB = bodyCenter.apply(elemB);
            t = System.currentTimeMillis();
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t, 0, pB.x, pB.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_DRAGGED, t + 10, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, pB.x + 40, pB.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 20, 0, pB.x + 40, pB.y, 1, false, MouseEvent.BUTTON1));
            if (!elemB.getPos().equals(new de.neemann.digital.draw.graphics.Vector(240, 200)))
                throw new AssertionError("Bug #5: dragging unselected element B did not move it, got " + elemB.getPos());
            cc.getUndoAction().actionPerformed(null);
            elemA = cc.getCircuit().getElements().get(0);
            elemB = cc.getCircuit().getElements().get(1);
            elemC = cc.getCircuit().getElements().get(2);

            // 7. Double-click pickup on multi-selection (Bug #5 & #7 near wire on elemA)
            pA = bodyCenter.apply(elemA);
            pC = bodyCenter.apply(elemC);
            clickAt.accept(pA, 0);
            clickAt.accept(pC, clickMod);
            t = System.currentTimeMillis();
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t, 0, pA.x, pA.y, 2, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 5, 0, pA.x, pA.y, 2, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_MOVED, t + 10, 0, pA.x + 40, pA.y, 0, false, MouseEvent.NOBUTTON));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t + 20, 0, pA.x + 40, pA.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 25, 0, pA.x + 40, pA.y, 1, false, MouseEvent.BUTTON1));
            if (!elemA.getPos().equals(new de.neemann.digital.draw.graphics.Vector(140, 100))
                    || !elemC.getPos().equals(new de.neemann.digital.draw.graphics.Vector(340, 300))
                    || !elemB.getPos().equals(new de.neemann.digital.draw.graphics.Vector(200, 200)))
                throw new AssertionError("Bug #5/#7: double-click pickup multi-select failed (A=" + elemA.getPos() + ", B=" + elemB.getPos() + ", C=" + elemC.getPos() + ")");
            cc.getUndoAction().actionPerformed(null);
            elemA = cc.getCircuit().getElements().get(0);
            elemC = cc.getCircuit().getElements().get(2);

            // 8. Wire multi-select with modifier + wire drag (Bug #6)
            Point pW1 = cc.transform(new de.neemann.digital.draw.graphics.Vector(130, 400));
            Point pW2 = cc.transform(new de.neemann.digital.draw.graphics.Vector(130, 440));
            clickAt.accept(pW1, 0);
            clickAt.accept(pW2, clickMod);
            if (cc.getSelectedWires().size() != 2)
                throw new AssertionError("Bug #6: expected 2 selected wires, got " + cc.getSelectedWires().size());
            t = System.currentTimeMillis();
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_PRESSED, t, 0, pW1.x, pW1.y, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_DRAGGED, t + 10, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, pW1.x, pW1.y + 40, 1, false, MouseEvent.BUTTON1));
            cc.dispatchEvent(new MouseEvent(cc, MouseEvent.MOUSE_RELEASED, t + 20, 0, pW1.x, pW1.y + 40, 1, false, MouseEvent.BUTTON1));
            if (cc.getSelectedWires().size() != 2)
                throw new AssertionError("Bug #6: selectedWires lost after wire drag");
            for (de.neemann.digital.draw.elements.Wire sw : cc.getSelectedWires()) {
                if (!cc.getCircuit().getWires().contains(sw))
                    throw new AssertionError("Bug #1/#6: stale wire reference left in selectedWires after drag");
            }

            // 9. Rotate action in mouseNormal persistent selection (Bug #9)
            cc.setSelection(elemA);
            if (!cc.getRotateAction().isEnabled())
                throw new AssertionError("Bug #9: rotateAction should be enabled for persistent selection");
            int rotBefore = elemA.getRotate();
            cc.getRotateAction().actionPerformed(null);
            if (elemA.getRotate() != ((rotBefore + 1) & 3))
                throw new AssertionError("Bug #9: rotateAction did not rotate selected element");

            // 10. Mode switch & setCircuit clear selection (Bug #8)
            cc.setSelection(elemA);
            cc.setModeAndReset(true, de.neemann.digital.core.SyncAccess.NOSYNC);
            if (cc.hasSelection())
                throw new AssertionError("Bug #8: entering run mode did not clear selection");
            cc.setModeAndReset(false, de.neemann.digital.core.SyncAccess.NOSYNC);
            cc.setSelection(elemA);
            cc.setCircuit(new Circuit());
            if (cc.hasSelection())
                throw new AssertionError("Bug #8: setCircuit did not clear selection");
        });
    }

    private static void dispatchMouseClicks(SelectTree tree, Rectangle bounds, int maxClicks) throws Exception {
        for (int clickCount = 1; clickCount <= maxClicks; clickCount++) {
            int count = clickCount;
            SwingUtilities.invokeAndWait(() -> tree.dispatchEvent(new MouseEvent(tree,
                    MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                    bounds.x + 8, bounds.y + bounds.height / 2, count, false, MouseEvent.BUTTON1)));
        }
    }
}

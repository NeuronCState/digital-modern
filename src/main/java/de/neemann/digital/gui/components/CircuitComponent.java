/*
 * Copyright (c) 2016 Helmut Neemann
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.components;

import de.neemann.digital.core.*;
import de.neemann.digital.core.element.*;
import de.neemann.digital.core.io.Const;
import de.neemann.digital.core.io.In;
import de.neemann.digital.core.io.InValue;
import de.neemann.digital.core.io.Out;
import de.neemann.digital.core.switching.Switch;
import de.neemann.digital.core.wiring.Clock;
import de.neemann.digital.draw.elements.*;
import de.neemann.digital.draw.graphics.Polygon;
import de.neemann.digital.draw.graphics.Vector;
import de.neemann.digital.draw.graphics.*;
import de.neemann.digital.draw.library.*;
import de.neemann.digital.draw.model.Net;
import de.neemann.digital.draw.model.NetList;
import de.neemann.digital.draw.shapes.CustomCircuitShapeType;
import de.neemann.digital.draw.shapes.Drawable;
import de.neemann.digital.draw.shapes.InputShape;
import de.neemann.digital.draw.shapes.ShapeFactory;
import de.neemann.digital.gui.Main;
import de.neemann.digital.gui.Settings;
import de.neemann.digital.gui.components.data.DummyElement;
import de.neemann.digital.gui.components.modification.*;
import de.neemann.digital.lang.Lang;
import de.neemann.digital.testing.TestCaseElement;
import de.neemann.digital.undo.*;
import de.neemann.gui.*;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.*;

import static de.neemann.digital.draw.shapes.GenericShape.SIZE;
import static de.neemann.digital.draw.shapes.GenericShape.SIZE2;
import static de.neemann.digital.gui.components.modification.ModificationOfVisualElement.getToolTipName;

/**
 * Component which shows the circuit.
 * ToDo: refactoring of repaint logic. Its to complex now.
 * ToDo: class is to large, move the MouseController classes to their own package
 */
public class CircuitComponent extends JComponent implements ChangedListener, LibraryListener {
    /**
     * The delete icon, also used from {@link de.neemann.digital.gui.components.terminal.TerminalDialog}
     */
    public static final Icon ICON_DELETE = IconCreator.create("delete.png");
    /**
     * The copy icon, also used from {@link de.neemann.digital.gui.components.terminal.TerminalDialog}
     */
    public static final Icon ICON_COPY = IconCreator.create("edit-copy.png");
    private static final Icon ICON_UNDO = IconCreator.create("edit-undo.png");
    private static final Icon ICON_REDO = IconCreator.create("edit-redo.png");
    private static final ArrayList<Key> ATTR_LIST = new ArrayList<>();

    private static final double MAX_SCALE = 50;
    private static final double MIN_SCALE = 0.01;

    static {
        ATTR_LIST.add(Keys.LABEL);
        ATTR_LIST.add(Keys.WIDTH);
        ATTR_LIST.add(Keys.SHAPE_TYPE);
        ATTR_LIST.add(Keys.CUSTOM_SHAPE);
        ATTR_LIST.add(Keys.HEIGHT);
        ATTR_LIST.add(Keys.PINCOUNT);
        ATTR_LIST.add(Keys.BACKGROUND_COLOR);
        ATTR_LIST.add(Keys.DESCRIPTION);
        ATTR_LIST.add(Keys.LOCKED_MODE);
        ATTR_LIST.add(Keys.ROMMANAGER);
        ATTR_LIST.add(Keys.SHOW_DATA_TABLE);
        ATTR_LIST.add(Keys.SHOW_DATA_GRAPH);
        ATTR_LIST.add(Keys.SHOW_DATA_GRAPH_MICRO);
        ATTR_LIST.add(Keys.SETTINGS_MAX_STEP_COUNT);
        ATTR_LIST.add(Keys.PRELOAD_PROGRAM);
        ATTR_LIST.add(Keys.PROGRAM_TO_PRELOAD);
        ATTR_LIST.add(Keys.BIG_ENDIAN_SETTING);
        ATTR_LIST.add(Keys.SKIP_HDL);
        ATTR_LIST.add(Keys.IS_GENERIC);
        ATTR_LIST.add(Keys.OSCILLATION_DETECTION_COUNTER);
        ATTR_LIST.add(Keys.RECOVER_FROM_OSCILLATION);
    }


    /**
     * @return returns the list of circuit attributes
     */
    public static ArrayList<Key> getAttrList() {
        return ATTR_LIST;
    }

    private static final String DEL_ACTION = "myDelAction";
    private static final int MOUSE_BORDER_SMALL = 10;
    private static final int MOUSE_BORDER_LARGE = 50;

    private static final int DRAG_DISTANCE = (int) (SIZE2 * Screen.getInstance().getScaling());

    private final Main parent;
    private final ElementLibrary library;
    private final HashSet<Drawable> highLighted;
    private final ToolTipAction deleteAction;
    private final MouseController mouseNormal;
    private final MouseControllerInsertElement mouseInsertElement;
    private final MouseControllerMoveElement mouseMoveElement;
    private final MouseControllerMoveWire mouseMoveWire;
    private final MouseControllerWireDiag mouseWireDiag;
    private final MouseControllerWireRect mouseWireRect;
    private final MouseControllerDragWireEnd mouseDragWireEnd;
    private final MouseControllerWireSplit mouseWireSplit;
    private final MouseControllerSelect mouseSelect;
    private final MouseControllerMoveSelected mouseMoveSelected;
    private final MouseController mouseRun;
    private final MouseControllerInsertCopied mouseInsertList;
    private final MouseControllerResizeRect mouseResizeRect;
    private final Cursor moveCursor;
    private final ToolTipAction copyAction;
    private final ToolTipAction cutAction;
    private final ToolTipAction pasteAction;
    private final ToolTipAction rotateAction;
    private final ToolTipAction undoAction;
    private final ToolTipAction redoAction;
    private final ToolTipAction autoLayoutAction;
    private UndoManager<Circuit> undoManager;
    private final List<ChangedListener> externalListeners = new ArrayList<>();
    private final List<Runnable> selectionListeners = new ArrayList<>();
    private final ShapeFactory shapeFactory;
    private Pin hoveredPin;
    private Vector hoveredPinPos;
    private Vector hoveredWirePos;
    private final Mouse mouse = Mouse.getMouse();

    private MouseController activeMouseController;
    private AffineTransform transform = new AffineTransform();
    private Vector lastMousePos;
    private SyncAccess modelSync = SyncAccess.NOSYNC;
    private boolean isManualScale;
    private boolean graphicHasChangedFlag = true;
    private boolean hadFocusAtClick = true;
    private boolean lockMessageShown = false;
    private boolean antiAlias = true;
    private double lastScaleX = 0;

    private Style highLightStyle = Style.HIGHLIGHT;
    private Circuit shallowCopy;
    private CircuitScrollPanel circuitScrollPanel;
    private TutorialListener tutorialListener;
    private boolean toolTipHighlighted = false;
    private NetList toolTipNetList;
    private String lastUsedTunnelName;
    private boolean presentationMode;

    // --- Selection state (click-to-select + long-press-to-drag model) ---
    private final HashSet<VisualElement> selectedElements = new HashSet<>();
    private final HashSet<Wire> selectedWires = new HashSet<>();
    /**
     * Delay after which a long press picks up an unselected element so it can be
     * dragged without keeping the pointer pressed. Mouse mode only: in touch mode
     * the long press is reserved for the context menu, see {@link #LONG_PRESS_MENU_MS}.
     */
    private static final int LONG_PRESS_PICKUP_MS = 350;
    /**
     * Delay after which a long press opens the context menu.
     */
    private static final int LONG_PRESS_MENU_MS = 550;
    /**
     * Style used to render the selection outline (dashed highlight color).
     */
    private static final Style SELECTION_STYLE = Style.DASH.deriveColor(ColorKey.HIGHLIGHT);

    /**
     * Creates a new instance
     *
     * @param parent       the parent window
     * @param library      the library used to edit the attributes of the elements
     * @param shapeFactory the shapeFactory used for copied elements
     */
    public CircuitComponent(Main parent, ElementLibrary library, ShapeFactory shapeFactory) {
        this.parent = parent;
        this.library = library;
        this.shapeFactory = shapeFactory;
        highLighted = new HashSet<>();

        rotateAction = new ToolTipAction(Lang.get("menu_rotate")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                activeMouseController.rotate();
            }
        }.setEnabledChain(false).setAccelerator("R").enableAcceleratorIn(this);

        cutAction = createCutAction(shapeFactory);
        copyAction = createCopyAction(shapeFactory);
        pasteAction = createPasteAction(shapeFactory);

        deleteAction = new ToolTipAction(Lang.get("menu_delete"), ICON_DELETE) {
            @Override
            public void actionPerformed(ActionEvent e) {
                activeMouseController.delete();
            }
        }.setToolTip(Lang.get("menu_delete_tt"));

        undoAction = new ToolTipAction(Lang.get("menu_undo"), ICON_UNDO) {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                undo();
            }
        }.setToolTipProvider(this::getUndoToolTip).setToolTip(Lang.get("menu_undo_tt")).setAcceleratorCTRLplus('Z').enableAcceleratorIn(this);

        redoAction = new ToolTipAction(Lang.get("menu_redo"), ICON_REDO) {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                redo();
            }
        }.setToolTipProvider(this::getRedoToolTip).setToolTip(Lang.get("menu_redo_tt")).setAcceleratorCTRLplus('Y').enableAcceleratorIn(this);
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, ToolTipAction.getCTRLMask() | InputEvent.SHIFT_DOWN_MASK), "modernRedoShiftZ");
        getActionMap().put("modernRedoShiftZ", redoAction);

        ToolTipAction escapeAction = new ToolTipAction("Escape") {
            @Override
            public void actionPerformed(ActionEvent e) {
                activeMouseController.escapePressed();
            }
        }.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)).enableAcceleratorIn(this);
        getActionMap().put("escapeAction", escapeAction);

        ToolTipAction flipWireAction = new ToolTipAction("flipWire") {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (activeMouseController instanceof MouseControllerWireRect)
                    ((MouseControllerWireRect) activeMouseController).flipWire();
                else if (activeMouseController instanceof MouseControllerDragWireEnd)
                    ((MouseControllerDragWireEnd) activeMouseController).flipWire();
            }
        }.setAccelerator("F").enableAcceleratorIn(this);
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "flipWireSpace");
        getActionMap().put("flipWireSpace", flipWireAction);

        autoLayoutAction = new ToolTipAction(
                de.neemann.digital.gui.modern.ModernUI.words("自动整理布局", "Auto Layout"),
                createAutoLayoutIcon()) {
            @Override
            public void actionPerformed(ActionEvent e) {
                autoLayoutCircuit();
            }
        }.setToolTip(de.neemann.digital.gui.modern.ModernUI.words(
                "根据现有元件与逻辑关系自动排列元件并避障走线",
                "Automatically arrange components and route wires without overlapping"));

        new ToolTipAction("splitWire") {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (activeMouseController == mouseNormal && lastMousePos != null) {
                    Vector pos = getPosVector(lastMousePos.x, lastMousePos.y);
                    Wire w = getCircuit().getWireAt(pos, SIZE2);
                    if (w != null)
                        mouseWireSplit.activate(w, pos);
                }
            }
        }.setAccelerator("S").enableAcceleratorIn(this);

        createAdditionalShortcuts(shapeFactory);

        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), DEL_ACTION);
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), DEL_ACTION);
        getActionMap().put(DEL_ACTION, deleteAction);

        registerNudgeKey(KeyEvent.VK_LEFT, -SIZE, 0, "nudgeLeft");
        registerNudgeKey(KeyEvent.VK_RIGHT, SIZE, 0, "nudgeRight");
        registerNudgeKey(KeyEvent.VK_UP, 0, -SIZE, "nudgeUp");
        registerNudgeKey(KeyEvent.VK_DOWN, 0, SIZE, "nudgeDown");

        setFocusable(true);

        final java.util.concurrent.atomic.AtomicLong lastTrackpadScrollMs = new java.util.concurrent.atomic.AtomicLong();
        addMouseWheelListener(e -> {
            // Distinguish continuous two-finger trackpad/touchscreen panning from
            // discrete physical mouse wheel clicks (even during fast two-finger
            // swipes where wheelRotation briefly becomes non-zero).
            double precise = e.getPreciseWheelRotation();
            long now = System.currentTimeMillis();
            boolean isFractional = e.getWheelRotation() == 0
                    || (precise != 0.0 && Math.abs(precise - Math.rint(precise)) > 1e-4);
            if (isFractional && !e.isMetaDown() && !e.isControlDown()) {
                lastTrackpadScrollMs.set(now);
            }
            boolean isTrackpadPan = !e.isMetaDown() && !e.isControlDown()
                    && (isFractional || (now - lastTrackpadScrollMs.get()) < 180L);
            if (isTrackpadPan) {
                double scroll = precise != 0.0 ? precise : e.getWheelRotation();
                if (scroll != 0) {
                    double s = transform.getScaleX();
                    double step = -scroll * 24.0 / s;
                    if (e.isShiftDown())
                        transform.translate(step, 0);
                    else
                        transform.translate(0, step);
                    isManualScale = true;
                    if (circuitScrollPanel != null)
                        circuitScrollPanel.transformChanged(transform);
                    graphicHasChanged();
                }
                return;
            }
            // Two-finger pinch-to-zoom on Windows / iOS touch bridge (Ctrl+MouseWheel):
            // spreading two fingers outward produces positive notches -> zoom IN.
            // Plain physical mouse scroll wheel keeps standard zoom behavior.
            final double f;
            if (e.isMetaDown() || e.isControlDown()) {
                double notches = precise != 0.0 ? precise : e.getWheelRotation();
                f = Math.pow(0.93, -notches);
            } else {
                f = Math.pow(0.95, e.getWheelRotation());
            }
            zoomAt(e.getX(), e.getY(), f);
        });

        // Native macOS trackpad pinch-to-zoom via AppKit NSEventMaskMagnify
        de.neemann.digital.gui.modern.Vibrancy.attachPinchZoom(this, (scaleFactor, x, y) -> zoomAt(x, y, scaleFactor));

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent componentEvent) {
                if (!isManualScale)
                    fitCircuit();
            }
        });

        Cursor normalCursor = new Cursor(Cursor.DEFAULT_CURSOR);
        moveCursor = new Cursor(Cursor.MOVE_CURSOR);
        mouseNormal = new MouseControllerNormal(normalCursor);
        mouseInsertElement = new MouseControllerInsertElement(normalCursor);
        mouseInsertList = new MouseControllerInsertCopied(normalCursor);
        mouseMoveElement = new MouseControllerMoveElement(normalCursor);
        mouseMoveWire = new MouseControllerMoveWire(normalCursor);
        Cursor crosshairCursor = new Cursor(Cursor.CROSSHAIR_CURSOR);
        mouseWireRect = new MouseControllerWireRect(crosshairCursor);
        mouseWireDiag = new MouseControllerWireDiag(crosshairCursor);
        mouseDragWireEnd = new MouseControllerDragWireEnd(crosshairCursor);
        mouseWireSplit = new MouseControllerWireSplit(crosshairCursor);
        mouseSelect = new MouseControllerSelect(new Cursor(Cursor.CROSSHAIR_CURSOR));
        mouseMoveSelected = new MouseControllerMoveSelected(moveCursor);
        mouseRun = new MouseControllerRun(normalCursor);
        mouseResizeRect = new MouseControllerResizeRect(normalCursor);

        undoManager = new UndoManager<>(new Circuit());
        addListener(this);

        MouseDispatcher dispatcher = new MouseDispatcher();
        addMouseMotionListener(dispatcher);
        addMouseListener(dispatcher);

        enableFavoritePositions();

        mouseNormal.activate();

        if (parent != null) {
            parent.addWindowListener(new WindowAdapter() {
                @Override
                public void windowDeactivated(WindowEvent e) {
                    if (!(activeMouseController instanceof MouseControllerWizard || activeMouseController == mouseSelect))
                        activeMouseController.escapePressed();
                }
            });
        }

        setToolTipText("");
        installCanvasDropHandler();
    }

    private void installCanvasDropHandler() {
        setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor))
                    return true;
                if (support.isDataFlavorSupported(DataFlavor.stringFlavor) && !isLocked())
                    return true;
                return false;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) return false;
                try {
                    if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        Object data = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        if (data instanceof List<?> list && parent != null) {
                            ArrayList<File> files = new ArrayList<>();
                            for (Object o : list) {
                                if (o instanceof File f) files.add(f);
                            }
                            if (!files.isEmpty()) {
                                parent.openDroppedFiles(files);
                                return true;
                            }
                        }
                        return false;
                    }
                    if (support.isDataFlavorSupported(DataFlavor.stringFlavor) && !isLocked()) {
                        Object data = support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                        if (data instanceof String s && s.startsWith(de.neemann.digital.gui.components.tree.SelectTree.DRAG_PREFIX)) {
                            String elementName = s.substring(de.neemann.digital.gui.components.tree.SelectTree.DRAG_PREFIX.length());
                            Point dropPt = support.getDropLocation().getDropPoint();
                            Vector worldPos = raster(getPosVector(dropPt.x, dropPt.y));
                            if (parent != null) parent.ensureModelIsStopped();
                            VisualElement ve = new VisualElement(elementName).setShapeFactory(shapeFactory);
                            ve.setPos(toMinRaster(worldPos, needsMinRaster(ve)));
                            modify(new ModifyInsertElement(ve));
                            insertWires(ve);
                            reconcileSelection(Collections.singletonList(ve), null);
                            requestFocusInWindow();
                            return true;
                        }
                    }
                } catch (Exception ignored) {
                }
                return false;
            }
        });
    }

    private void enableFavoritePositions() {
        for (int j = 1; j <= 9; j++) {
            final int i = j;
            final Key<TransformHolder> key = new Key<>("view" + i, TransformHolder::new);
            new ToolTipAction("CTRL+" + i) {
                @Override
                public void actionPerformed(ActionEvent actionEvent) {
                    ElementAttributes attr = new ElementAttributes(getCircuit().getAttributes());
                    attr.set(key, new TransformHolder(transform));
                    modify(new ModifyCircuitAttributes(attr));
                }
            }.setAcceleratorCTRLplus((char) ('0' + i)).enableAcceleratorIn(this);
            new ToolTipAction("" + i) {
                @Override
                public void actionPerformed(ActionEvent actionEvent) {
                    TransformHolder transformHolder = getCircuit().getAttributes().get(key);
                    if (!transformHolder.isIdentity()) {
                        transform = transformHolder.createAffineTransform();
                        isManualScale = true;
                        graphicHasChanged();
                        if (circuitScrollPanel != null)
                            circuitScrollPanel.transformChanged(transform);
                    }
                }
            }.setAccelerator(KeyStroke.getKeyStroke((char) ('0' + i), 0)).enableAcceleratorIn(this);
        }
    }

    private void createAdditionalShortcuts(ShapeFactory shapeFactory) {
        new ToolTipAction("diagWire") {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (activeMouseController instanceof MouseControllerWireDiag)
                    ((MouseControllerWireDiag) activeMouseController).rectangularWire();
                else if (activeMouseController instanceof MouseControllerWireRect)
                    ((MouseControllerWireRect) activeMouseController).diagonalWire();
            }
        }.setAccelerator("D").enableAcceleratorIn(this);

        new ToolTipAction("selectAll") {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                if (activeMouseController == mouseNormal) {
                    selectAll();
                }
            }
        }.setAcceleratorCTRLplus('A').enableAcceleratorIn(this);

        new ToolTipAction("duplicate") {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                ArrayList<Movable> elements = getSelectedElements(shapeFactory);
                if (elements != null) {
                    activeMouseController.escapePressed();
                    ArrayList<Movable> copiedElements = new ArrayList<>();
                    for (Movable m : elements) {
                        if (m instanceof Wire)
                            copiedElements.add(new Wire((Wire) m));
                        else if (m instanceof VisualElement)
                            copiedElements.add(new VisualElement((VisualElement) m));
                    }
                    setPartsToInsert(copiedElements, null);
                }
            }
        }.setAcceleratorCTRLplus('D').enableAcceleratorIn(this);

        new ToolTipAction("insertTunnel") {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                if (activeMouseController == mouseNormal) {
                    VisualElement tunnel =
                            new VisualElement(Tunnel.DESCRIPTION.getName())
                                    .setShapeFactory(shapeFactory);
                    setPartToInsert(tunnel);
                }
            }
        }.setAccelerator("T").enableAcceleratorIn(this);

        new ToolTipAction("pipetteCopy") {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                if (activeMouseController == mouseNormal) {
                    VisualElement ve = getActualVisualElement();
                    if (ve != null) {
                        // Insert a copy of the element, retaining the attributes.
                        setPartToInsert(new VisualElement(ve));
                    }
                }
            }
        }.setAccelerator("Q").enableAcceleratorIn(this);

        new ToolTipAction("pipette") {
            @Override
            public void actionPerformed(ActionEvent actionEvent) {
                if (activeMouseController == mouseNormal) {
                    VisualElement ve = getActualVisualElement();
                    if (ve != null) {
                        // Insert the element using default attributes.
                        VisualElement insert = new VisualElement(ve.getElementName()).setShapeFactory(shapeFactory);
                        setPartToInsert(insert);
                    }
                }
            }
        }.setAcceleratorCTRLplus("Q").enableAcceleratorIn(this);

        ToolTipAction plus = new PlusMinusAction(1).setAccelerator("PLUS").enableAcceleratorIn(this);
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ADD, 0), plus);

        ToolTipAction minus = new PlusMinusAction(-1).setAccelerator("MINUS").enableAcceleratorIn(this);
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, 0), minus);

        new ToolTipAction(Lang.get("menu_programDiode")) {
            @Override
            public void actionPerformed(ActionEvent e) { // is allowed also if locked!
                VisualElement ve = getActualVisualElement();
                if (ve != null) {
                    if (CircuitComponent.this.library.isProgrammable(ve.getElementName())) {
                        boolean blown = ve.getElementAttributes().get(Keys.BLOWN);
                        modify(new ModifyAttribute<>(ve, Keys.BLOWN, !blown));
                    } else if (ve.equalsDescription(Switch.DESCRIPTION)) {
                        boolean closed = ve.getElementAttributes().get(Keys.CLOSED);
                        modify(new ModifyAttribute<>(ve, Keys.CLOSED, !closed));
                    }
                }
            }
        }.setAccelerator("P").enableAcceleratorIn(this);
    }

    private ToolTipAction createPasteAction(ShapeFactory shapeFactory) {
        return new ToolTipAction(Lang.get("menu_paste")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!isLocked()) {
                    Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                    try {
                        Object data = clipboard.getData(DataFlavor.stringFlavor);
                        if (data instanceof String) {
                            Vector posVector = lastMousePos != null
                                    ? getPosVector(lastMousePos.x, lastMousePos.y)
                                    : getPosVector(0, 0);
                            ArrayList<Movable> elements = CircuitTransferable.createList(data, shapeFactory);
                            if (elements != null)
                                setPartsToInsert(elements, posVector);
                        }
                    } catch (Exception e1) {
                        e1.printStackTrace();
                        SwingUtilities.invokeLater(new ErrorMessage(Lang.get("msg_clipboardContainsNoImportableData")).setComponent(CircuitComponent.this));
                    }
                }
            }
        }.setAcceleratorCTRLplus('V').enableAcceleratorIn(this);
    }

    private ToolTipAction createCutAction(ShapeFactory shapeFactory) {
        return new ToolTipAction(Lang.get("menu_cut")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!isLocked()) {
                    if (activeMouseController instanceof MouseControllerSelect) {
                        MouseControllerSelect mcs = ((MouseControllerSelect) activeMouseController);
                        Vector min = Vector.min(mcs.corner1, mcs.corner2);
                        Vector max = Vector.max(mcs.corner1, mcs.corner2);
                        ArrayList<Movable> elements = getCircuit().copyElementsToMove(min, max, shapeFactory);
                        if (elements != null) {
                            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                            clipboard.setContents(new CircuitTransferable(elements), null);
                            modify(new ModifyDeleteRect(min, max));
                            activeMouseController.escapePressed();
                        }
                    } else if (activeMouseController == mouseNormal && hasSelection()) {
                        ArrayList<Movable> elements = getSelectedElements(shapeFactory);
                        if (elements != null && !elements.isEmpty()) {
                            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                            clipboard.setContents(new CircuitTransferable(elements), null);
                            deleteSelection();
                        }
                    }
                }
            }
        }.setEnabledChain(false).setAcceleratorCTRLplus('X').enableAcceleratorIn(this);
    }

    private ToolTipAction createCopyAction(ShapeFactory shapeFactory) {
        return new ToolTipAction(Lang.get("menu_copy"), ICON_COPY) {
            @Override
            public void actionPerformed(ActionEvent e) {
                ArrayList<Movable> elements = getSelectedElements(shapeFactory);
                if (elements != null) {
                    Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                    clipboard.setContents(new CircuitTransferable(elements), null);
                    activeMouseController.escapePressed();
                }
            }
        }.setEnabledChain(false).setAcceleratorCTRLplus('C').enableAcceleratorIn(this);
    }

    private ArrayList<Movable> getSelectedElements(ShapeFactory shapeFactory) {
        ArrayList<Movable> elements = null;
        if (activeMouseController instanceof MouseControllerSelect) {
            MouseControllerSelect mcs = ((MouseControllerSelect) activeMouseController);
            elements = getCircuit().copyElementsToMove(Vector.min(mcs.corner1, mcs.corner2), Vector.max(mcs.corner1, mcs.corner2), shapeFactory);
        } else if (activeMouseController instanceof MouseControllerMoveElement) {
            MouseControllerMoveElement mcme = ((MouseControllerMoveElement) activeMouseController);
            elements = new ArrayList<>();
            elements.add(mcme.visualElement);
        } else if (activeMouseController == mouseNormal && hasSelection()) {
            elements = new ArrayList<>();
            for (VisualElement ve : selectedElements)
                elements.add(new VisualElement(ve).setShapeFactory(shapeFactory));
            for (Wire w : selectedWires)
                elements.add(new Wire(w));
            if (elements.isEmpty())
                elements = null;
        }
        return elements;
    }


    /**
     * Opens the attribute editor
     */
    public void editCircuitAttributes() {
        ElementAttributes modifiedAttributes =
                new AttributeDialog(parent, ATTR_LIST, getCircuit().getAttributes())
                        .setDialogTitle(Lang.get("menu_editAttributes"))
                        .showDialog();
        if (modifiedAttributes != null)
            modify(new ModifyCircuitAttributes(modifiedAttributes));
    }

    /**
     * Apply a modification
     *
     * @param modification the modification
     */
    public void modify(Modification<Circuit> modification) {
        try {
            if (modification != null) {
                toolTipNetList = null;
                undoManager.apply(modification);
                if (tutorialListener != null)
                    tutorialListener.modified(modification);
                if (circuitScrollPanel != null)
                    circuitScrollPanel.sizeChanged();
            }
        } catch (ModifyException e) {
            throw new RuntimeException("internal error in modify", e);
        }
    }

    /**
     * invalidates the image buffer and calls repaint();
     */
    public void graphicHasChanged() {
        graphicHasChangedFlag = true;
        repaint();
    }

    /**
     * undo last action
     */
    private void undo() {
        if (activeMouseController != mouseNormal)
            activeMouseController.escapePressed();
        else {
            if (!isLocked() && undoManager.undoAvailable()) {
                try {
                    clearSelection();
                    undoManager.undo();
                } catch (ModifyException e) {
                    throw new RuntimeException("internal error in undo", e);
                }
            }
        }
    }

    private String getUndoToolTip() {
        if (undoManager.undoAvailable())
            return Lang.get("mod_undo_N", undoManager.getUndoModification().toString());
        else
            return Lang.get("menu_undo_tt");
    }

    /**
     * redo last undo
     */
    private void redo() {
        if (activeMouseController != mouseNormal)
            activeMouseController.escapePressed();
        else {
            if (!isLocked() && undoManager.redoAvailable()) {
                try {
                    clearSelection();
                    undoManager.redo();
                } catch (ModifyException e) {
                    throw new RuntimeException("internal error in redo", e);
                }
            }
        }
    }

    private String getRedoToolTip() {
        if (undoManager.redoAvailable())
            return Lang.get("mod_redo_N", undoManager.getRedoModification().toString());
        else
            return Lang.get("menu_redo_tt");
    }

    /**
     * save the circuit
     *
     * @param filename the filename
     * @throws IOException IOException
     */
    public void save(File filename) throws IOException {
        getCircuit().save(filename);
        try {
            undoManager.applyWithoutHistory(circuit -> circuit.setOrigin(filename));
        } catch (ModifyException e) {
            throw new RuntimeException("internal error in save", e);
        }
        undoManager.saved();
    }

    /**
     * @return the main frame
     */
    public Main getMain() {
        return parent;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        if (toolTipHighlighted) {
            toolTipHighlighted = false;
            removeHighLighted();
        }

        Circuit circuit = getCircuitOrShallowCopy();

        Vector pos = getPosVector(event);
        VisualElement ve = circuit.getElementAt(pos);
        if (ve != null) {
            if (presentationMode)
                return null;

            Pin p = ve.getPinAt(raster(pos));
            if (p != null)
                return createPinToolTip(p);

            try {
                ElementTypeDescription etd = library.getElementType(ve.getElementName());
                String tt = etd.getDescription(ve.getElementAttributes());
                final String pin = ve.getElementAttributes().get(Keys.PINNUMBER);
                if (pin.length() > 0)
                    tt += " (" + Lang.get("msg_pin_N", pin) + ")";
                return checkToolTip(tt);
            } catch (ElementNotFoundException e) {
                return null;
            }
        }

        Wire w = circuit.getWireAt(pos, (int) (SIZE2 / transform.getScaleX()));
        if (w != null) {
            ObservableValue v = w.getValue();
            if (v != null)
                return v.getValueString();
            else {
                if (Settings.getInstance().get(Keys.SETTINGS_WIRETOOLTIP))
                    if (highLighted == null || highLighted.isEmpty() || toolTipHighlighted) {
                        try {
                            if (toolTipNetList == null)
                                toolTipNetList = new NetList(getCircuit());
                            Net n = toolTipNetList.getNetOfPos(w.p1);
                            if (n != null) {
                                removeHighLighted();
                                addHighLighted(n.getWires());
                                toolTipHighlighted = true;
                            }
                        } catch (PinException e) {
                            e.printStackTrace();
                        }
                    }
            }
        }

        return null;
    }

    private String createPinToolTip(Pin p) {
        String text = p.getName();
        final String des = p.getDescription();
        if (des != null && des.length() > 0) {
            text += ": " + des;
        }
        String pinNumber = p.getPinNumber();
        if (pinNumber != null && pinNumber.length() > 0)
            text += " (" + Lang.get("msg_pin_N", pinNumber) + ")";
        return checkToolTip(text);
    }

    private String checkToolTip(String tt) {
        if (tt != null && tt.length() == 0)
            return null;
        else
            return new LineBreaker().toHTML().breakLines(tt);
    }

    /**
     * @return the delete action to put it to the toolbar
     */
    public ToolTipAction getDeleteAction() {
        return deleteAction;
    }

    /**
     * @return the cut action
     */
    public ToolTipAction getCutAction() {
        return cutAction;
    }

    /**
     * @return the copy action
     */
    public ToolTipAction getCopyAction() {
        return copyAction;
    }

    /**
     * @return the paste action
     */
    public ToolTipAction getPasteAction() {
        return pasteAction;
    }

    /**
     * @return the rotate action
     */
    public ToolTipAction getRotateAction() {
        return rotateAction;
    }

    /**
     * Sets the edit mode and resets the circuit
     *
     * @param runMode   true if running, false if editing
     * @param modelSync used to access the running model
     */
    public void setModeAndReset(boolean runMode, SyncAccess modelSync) {
        this.modelSync = modelSync;
        if (runMode) {
            clearSelection();
            redoAction.setEnabled(false);
            undoAction.setEnabled(false);
            mouseRun.activate();
        } else {
            enableUndoRedo();
            mouseNormal.activate();
            getCircuit().clearState();
        }
        requestFocusInWindow();

        if (tutorialListener != null)
            tutorialListener.modified(null);
    }

    private void enableUndoRedo() {
        redoAction.setEnabled(undoManager.redoAvailable());
        undoAction.setEnabled(undoManager.undoAvailable());
    }

    /**
     * @return the highlighted elements
     */
    public Collection<Drawable> getHighLighted() {
        return highLighted;
    }

    /**
     * Adds a drawable to the highlighted list
     *
     * @param drawable the drawable to add
     * @param <T>      type of drawable
     */
    public <T extends Drawable> void addHighLighted(T drawable) {
        if (drawable != null) {
            highLighted.add(drawable);
            graphicHasChanged();
        }
    }

    /**
     * Add a list of drawables to high light
     *
     * @param drawables the list of drawables
     */
    public void addHighLighted(Collection<? extends Drawable> drawables) {
        if (drawables != null) {
            highLighted.addAll(drawables);
            graphicHasChanged();
        }
    }

    /**
     * Adds all the wires representing the given value to the highlighted list
     *
     * @param values the value
     */
    public void addHighLightedWires(ImmutableList<ObservableValue> values) {
        if (values == null) return;

        HashSet<ObservableValue> ov = new HashSet<>(values);
        for (Wire w : getCircuit().getWires())
            if (ov.contains(w.getValue()))
                addHighLighted(w);
    }

    /**
     * remove all highlighted elements
     */
    public void removeHighLighted() {
        if (!highLighted.isEmpty()) {
            highLighted.clear();
            highLightStyle = Style.HIGHLIGHT;
            graphicHasChanged();
        }

    }

    // ------------------------------------------------------------------
    // Selection helpers (click-to-select / long-press-to-drag model).
    // Selection is independent of the temporary highLighted set used for
    // hover / wire-net / box-select feedback. It is owned by mouseNormal.
    // ------------------------------------------------------------------

    /**
     * Replaces the current selection with the given element.
     */
    public void setSelection(VisualElement element) {
        if (element == null) {
            clearSelection();
            return;
        }
        if (selectedElements.size() == 1 && selectedElements.contains(element)
                && selectedWires.isEmpty()) {
            return; // unchanged
        }
        selectedElements.clear();
        selectedWires.clear();
        selectedElements.add(element);
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Replaces the current selection with the given wire.
     */
    public void setSelection(Wire wire) {
        if (wire == null) {
            clearSelection();
            return;
        }
        if (selectedWires.size() == 1 && selectedWires.contains(wire)
                && selectedElements.isEmpty()) {
            return;
        }
        selectedElements.clear();
        selectedWires.clear();
        selectedWires.add(wire);
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Toggles the given element's membership in the selection.
     */
    public void toggleSelection(VisualElement element) {
        if (element == null) return;
        if (!selectedElements.remove(element)) {
            selectedElements.add(element);
        }
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Toggles the given wire's membership in the selection.
     */
    public void toggleSelection(Wire wire) {
        if (wire == null) return;
        if (!selectedWires.remove(wire)) {
            selectedWires.add(wire);
        }
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Adds the given element to the existing selection.
     */
    public void addToSelection(VisualElement element) {
        if (element == null) return;
        selectedElements.add(element);
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Adds the given wire to the existing selection.
     */
    public void addToSelection(Wire wire) {
        if (wire == null) return;
        selectedWires.add(wire);
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Replaces the current selection with everything in the given rect.
     */
    public void setSelectionFromRect(Vector min, Vector max) {
        ArrayList<Drawable> elements = getCircuit().getElementsToHighlight(min, max);
        selectedElements.clear();
        selectedWires.clear();
        if (elements != null) {
            for (Drawable d : elements) {
                if (d instanceof VisualElement)
                    selectedElements.add((VisualElement) d);
                else if (d instanceof Wire)
                    selectedWires.add((Wire) d);
            }
        }
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Selects every element and wire of the circuit.
     */
    public void selectAll() {
        selectedElements.clear();
        selectedWires.clear();
        selectedElements.addAll(getCircuit().getElements());
        selectedWires.addAll(getCircuit().getWires());
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * Clears the current selection.
     */
    public void clearSelection() {
        if (selectedElements.isEmpty() && selectedWires.isEmpty()) return;
        selectedElements.clear();
        selectedWires.clear();
        updateSelectionActions();
        graphicHasChanged();
    }

    /**
     * @return true if the selection is non-empty.
     */
    public boolean hasSelection() {
        return !selectedElements.isEmpty() || !selectedWires.isEmpty();
    }

    /**
     * @return the currently selected elements.
     */
    public HashSet<VisualElement> getSelectedElements() {
        return selectedElements;
    }

    /**
     * @return the currently selected wires.
     */
    public HashSet<Wire> getSelectedWires() {
        return selectedWires;
    }

    /**
     * Synchronises the toolbar / menu action enable state with the current selection.
     * Called whenever the selection changes. Only effective in mouseNormal.
     */
    public void addSelectionListener(Runnable listener) {
        if (listener != null && !selectionListeners.contains(listener))
            selectionListeners.add(listener);
    }

    private void notifySelectionListeners() {
        for (Runnable r : selectionListeners) r.run();
    }

    private void updateSelectionActions() {
        if (activeMouseController == mouseNormal) {
            boolean any = hasSelection();
            deleteAction.setEnabled(any);
            copyAction.setEnabled(any);
            cutAction.setEnabled(any);
            rotateAction.setEnabled(any);
            updateStatusSummary();
        }
        notifySelectionListeners();
    }

    private void updateStatusSummary() {
        if (parent == null || activeMouseController != mouseNormal) return;
        int pct = (int) Math.round(transform.getScaleX() * 100.0);
        boolean zh = java.util.Locale.getDefault().getLanguage().equals("zh");
        if (hasSelection()) {
            int total = selectedElements.size() + selectedWires.size();
            String msg = zh
                    ? ("已选中 " + total + " 项   ·   " + pct + "%")
                    : (total + " selected   ·   " + pct + "%");
            parent.setStatus(msg);
        } else {
            String msg = zh
                    ? ("就绪   ·   " + pct + "%")
                    : ("Ready   ·   " + pct + "%");
            parent.setStatus(msg);
        }
    }

    private void registerNudgeKey(int keyCode, int dx, int dy, String name) {
        getInputMap().put(KeyStroke.getKeyStroke(keyCode, 0), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                nudgeSelection(dx, dy);
            }
        });
    }

    /**
     * Moves the current selection by (dx, dy) in circuit coordinates as a
     * single undoable modification.
     */
    /**
     * @return the auto-layout & auto-route toolbar action
     */
    public ToolTipAction getAutoLayoutAction() {
        return autoLayoutAction;
    }

    /**
     * @return true if the canvas is currently in an interactive wire-drawing or wire-endpoint-dragging state
     */
    public boolean isWiring() {
        return activeMouseController instanceof MouseControllerWireRect
                || activeMouseController instanceof MouseControllerWireDiag
                || activeMouseController instanceof MouseControllerDragWireEnd;
    }

    /**
     * Automatically arranges components and re-routes all wires cleanly.
     */
    public void autoLayoutCircuit() {
        if (isLocked()) return;
        if (parent != null) parent.ensureModelIsStopped();
        if (activeMouseController != mouseNormal) {
            activeMouseController.escapePressed();
        }
        clearSelection();
        modify(CircuitAutoLayout.createAutoLayoutModification());
        fitCircuit();
    }

    private static Icon createAutoLayoutIcon() {
        return new Icon() {
            @Override
            public int getIconWidth() {
                return de.neemann.digital.gui.modern.ModernUI.scaled(18);
            }

            @Override
            public int getIconHeight() {
                return de.neemann.digital.gui.modern.ModernUI.scaled(18);
            }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                de.neemann.digital.gui.modern.ModernUI.applyQualityRenderingHints(g2);
                int w = getIconWidth();
                int h = getIconHeight();
                double s = w / 18.0;
                g2.translate(x, y);
                g2.scale(s, s);
                Color fg = c != null && !c.isEnabled()
                        ? UIManager.getColor("Label.disabledForeground")
                        : de.neemann.digital.gui.modern.ModernUI.ink();
                if (fg == null) fg = Color.DARK_GRAY;
                g2.setColor(fg);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Left two small input nodes
                g2.drawRoundRect(1, 2, 4, 4, 2, 2);
                g2.drawRoundRect(1, 12, 4, 4, 2, 2);
                // Right output block
                g2.drawRoundRect(12, 6, 5, 6, 2, 2);
                // Orthogonal routed wires
                g2.drawLine(5, 4, 8, 4);
                g2.drawLine(8, 4, 8, 8);
                g2.drawLine(8, 8, 12, 8);
                g2.drawLine(5, 14, 8, 14);
                g2.drawLine(8, 14, 8, 10);
                g2.drawLine(8, 10, 12, 10);
                g2.dispose();
            }
        };
    }

    public void nudgeSelection(int dx, int dy) {
        if (activeMouseController != mouseNormal || isLocked() || !hasSelection()) return;
        Vector delta = new Vector(dx, dy);
        if (selectedElements.size() == 1 && selectedWires.isEmpty()) {
            VisualElement ve = selectedElements.iterator().next();
            Vector nextPos = ve.getPos().add(delta);
            VisualElement expected = new VisualElement(ve);
            expected.setPos(nextPos);
            modify(CircuitAutoRouter.createMoveElementWithReroute(
                    ve, nextPos, ve.getRotate(),
                    Lang.get("mod_movedOrRotatedElement_N", getToolTipName(ve))));
            reconcileSelection(Collections.singletonList(expected), null);
            graphicHasChanged();
            return;
        }
        Vector[] b = getSelectionBounds();
        if (b[0] == null || b[1] == null) return;
        Vector center = raster(b[0].add(b[1]).div(2)).add(delta);
        ArrayList<VisualElement> expectedElements = new ArrayList<>();
        ArrayList<Wire> expectedWires = new ArrayList<>();
        for (VisualElement ve : selectedElements) {
            VisualElement copy = new VisualElement(ve);
            copy.move(delta);
            expectedElements.add(copy);
        }
        for (Wire w : selectedWires) {
            Wire copy = new Wire(w);
            copy.move(delta);
            expectedWires.add(copy);
        }
        modify(new ModifyMoveSelection(selectedElements, selectedWires, delta, 0, center));
        reconcileSelection(expectedElements, expectedWires);
        graphicHasChanged();
    }

    /**
     * Reconciles selectedElements and selectedWires against the current live
     * circuit after a modification (UndoManager deep-copies the circuit on the
     * very first modification, and Circuit.elementsMoved() may replace wires).
     */
    private void reconcileSelection(Collection<VisualElement> expectedElements, Collection<Wire> expectedWires) {
        selectedElements.clear();
        if (expectedElements != null && !expectedElements.isEmpty()) {
            List<VisualElement> liveElements = getCircuit().getElements();
            boolean[] used = new boolean[liveElements.size()];
            for (VisualElement expected : expectedElements) {
                for (int i = 0; i < liveElements.size(); i++) {
                    if (!used[i]) {
                        VisualElement live = liveElements.get(i);
                        if (live.getPos().equals(expected.getPos())
                                && live.getElementName().equals(expected.getElementName())) {
                            used[i] = true;
                            selectedElements.add(live);
                            break;
                        }
                    }
                }
            }
        }
        selectedWires.clear();
        if (expectedWires != null && !expectedWires.isEmpty()) {
            List<Wire> liveWires = getCircuit().getWires();
            for (Wire expected : expectedWires) {
                for (Wire live : liveWires) {
                    if (live.equalsContent(expected)) {
                        selectedWires.add(live);
                        break;
                    }
                }
            }
        }
        updateSelectionActions();
    }

    /**
     * Deletes everything in the current selection. Undoable as a single
     * combined modification.
     */
    public void deleteSelection() {
        if (isLocked()) return;
        if (selectedElements.isEmpty() && selectedWires.isEmpty()) return;
        if (selectedElements.isEmpty() && selectedWires.size() == 1) {
            // Fast path: single wire.
            Wire w = selectedWires.iterator().next();
            modify(new ModifyDeleteWire(w));
        } else {
            Modifications.Builder<Circuit> b = new Modifications.Builder<>(Lang.get("mod_deletedSelection"));
            for (Wire w : selectedWires)
                b.add(new ModifyDeleteWire(w));
            for (VisualElement ve : selectedElements)
                b.add(new ModifyDeleteElement(ve));
            modify(b.build());
        }
        clearSelection();
    }

    /**
     * Computes the bounding box of the current selection (elements + wires).
     * Returns an array of two Vectors: [min, max]. Either entry may be null
     * if the selection is empty or if some drawables do not report bounds.
     */
    private Vector[] getSelectionBounds() {
        return computeBounds(selectedElements, selectedWires);
    }

    private static Vector[] computeBounds(Collection<VisualElement> elements, Collection<Wire> wires) {
        Vector min = null;
        Vector max = null;
        for (VisualElement ve : elements) {
            GraphicMinMax mm = ve.getMinMax(false);
            if (mm == null) continue;
            Vector eMin = mm.getMin();
            Vector eMax = mm.getMax();
            if (eMin == null || eMax == null) continue;
            if (min == null) {
                min = new Vector(eMin);
                max = new Vector(eMax);
            } else {
                min = Vector.min(min, eMin);
                max = Vector.max(max, eMax);
            }
        }
        for (Wire w : wires) {
            Vector wMin = Vector.min(w.p1, w.p2);
            Vector wMax = Vector.max(w.p1, w.p2);
            if (min == null) {
                min = new Vector(wMin);
                max = new Vector(wMax);
            } else {
                min = Vector.min(min, wMin);
                max = Vector.max(max, wMax);
            }
        }
        return new Vector[]{min, max};
    }

    /**
     * Starts a group-move of the current selection (button-held drag).
     */
    private void startMoveSelectionFromMouse(Vector pos) {
        if (isLocked()) return;
        if (selectedElements.isEmpty() && selectedWires.isEmpty()) return;
        // Single-element selection uses the lighter MouseControllerMoveElement.
        if (selectedElements.size() == 1 && selectedWires.isEmpty()) {
            mouseMoveElement.activate(selectedElements.iterator().next(), pos);
            return;
        }
        mouseMoveSelected.activateSelection(selectedElements, selectedWires, pos);
    }

    /**
     * Starts a picked-up (follow-mouse without holding button) move of the
     * current selection, used for double-click gestures.
     */
    private void startMoveSelectionPickedUp(Vector pos) {
        if (isLocked()) return;
        if (selectedElements.isEmpty() && selectedWires.isEmpty()) return;
        if (selectedElements.size() == 1 && selectedWires.isEmpty()) {
            mouseMoveElement.activatePickedUp(selectedElements.iterator().next(), pos);
            return;
        }
        mouseMoveSelected.activateSelectionPickedUp(selectedElements, selectedWires, pos);
    }

    /**
     * Draws a dashed outline around every selected element and renders
     * selected wires in the selection style. Called from paintComponent.
     */
    private void drawSelection(Graphic gr) {
        for (Wire w : selectedWires)
            w.drawTo(gr, SELECTION_STYLE);
        for (VisualElement ve : selectedElements) {
            // Draw the element again on top of the normal paint in the selection
            // style so the dashed blue outline is visible regardless of the
            // element's normal color.
            GraphicMinMax mm = ve.getMinMax(false);
            Vector min = mm.getMin();
            Vector max = mm.getMax();
            if (min == null || max == null) continue;
            Vector pad = new Vector(SIZE, SIZE);
            Vector p1 = min.sub(pad);
            Vector p2 = new Vector(max.x + SIZE, min.y - SIZE);
            Vector p3 = max.add(pad);
            Vector p4 = new Vector(min.x - SIZE, max.y + SIZE);
            gr.drawLine(p1, p2, SELECTION_STYLE);
            gr.drawLine(p2, p3, SELECTION_STYLE);
            gr.drawLine(p3, p4, SELECTION_STYLE);
            gr.drawLine(p4, p1, SELECTION_STYLE);
        }
    }

    /**
     * Sets the style used to highlight components
     *
     * @param highLightStyle the style to highlight components
     */
    public void setHighLightStyle(Style highLightStyle) {
        this.highLightStyle = highLightStyle;
    }

    /**
     * @return the actual highlighted style
     */
    public Style getHighLightStyle() {
        return highLightStyle;
    }

    /**
     * Adds the given element to insert to the circuit
     *
     * @param element the element to insert
     */
    public void setPartToInsert(VisualElement element) {
        if (element.equalsDescription(Tunnel.DESCRIPTION)) {
            if (lastUsedTunnelName != null) {
                CopiedElementLabelRenamer.LabelInstance li =
                        CopiedElementLabelRenamer.LabelInstance.
                                create(Tunnel.DESCRIPTION.getName(), lastUsedTunnelName);
                if (li != null) {
                    lastUsedTunnelName = li.getLabel(1);
                }
                element.setAttribute(Keys.NETNAME, lastUsedTunnelName);
            }
        }

        if (parent != null)
            parent.ensureModelIsStopped();
        mouseInsertElement.activate(element);
        Point point = MouseInfo.getPointerInfo().getLocation();
        SwingUtilities.convertPointFromScreen(point, this);
        if (point.x < MOUSE_BORDER_LARGE || point.x > getWidth() - MOUSE_BORDER_SMALL
                || point.y < MOUSE_BORDER_LARGE || point.y > getHeight() - MOUSE_BORDER_SMALL) {

            if (point.x < MOUSE_BORDER_LARGE)
                point.x = MOUSE_BORDER_LARGE;
            else if (point.x > getWidth() - MOUSE_BORDER_SMALL)
                point.x = getWidth() - MOUSE_BORDER_SMALL;

            if (point.y < MOUSE_BORDER_LARGE)
                point.y = MOUSE_BORDER_LARGE;
            else if (point.y > getHeight() - MOUSE_BORDER_SMALL)
                point.y = getHeight() - MOUSE_BORDER_SMALL;

        }
        mouseInsertElement.updateMousePos(getPosVector(point.x, point.y));
        graphicHasChanged();
        requestFocus();
    }

    /**
     * Adds the given list of elements to insert to the circuit
     *
     * @param elements the list of elements to insert
     * @param pos      inserting position, maybe null
     */
    public void setPartsToInsert(ArrayList<Movable> elements, Vector pos) {
        removeHighLighted();
        if (parent != null)
            parent.ensureModelIsStopped();
        if (pos == null) {
            if (lastMousePos != null)
                pos = getPosVector(lastMousePos.x, lastMousePos.y);
            else
                pos = getPosVector(0, 0);
        }
        if (Settings.getInstance().get(Keys.SETTINGS_RENAME_LABELS))
            elements = new CopiedElementLabelRenamer(getCircuit(), elements).rename();
        mouseInsertList.activate(elements, pos);
        graphicHasChanged();
    }


    private BufferedImage buffer;

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);

        boolean newBufferRequired = buffer == null
                || getWidth() != buffer.getWidth()
                || getHeight() != buffer.getHeight();

        if (newBufferRequired && !isManualScale)
            fitCircuit();

        final double scaleX = transform.getScaleX();
        if (graphicHasChangedFlag || newBufferRequired) {

            if (newBufferRequired)
                buffer = getGraphicsConfiguration().createCompatibleImage(getWidth(), getHeight());

            Graphics2D gr2 = buffer.createGraphics();

            GraphicSwing gr = new GraphicSwing(gr2, (int) (2 / scaleX));
            gr.enableAntiAlias(antiAlias);

            gr2.setColor(ColorScheme.getSelected().getColor(ColorKey.BACKGROUND));
            gr2.fillRect(0, 0, getWidth(), getHeight());

            if (scaleX > 0.3 && Settings.getInstance().get(Keys.SETTINGS_GRID) && !presentationMode)
                drawGrid(gr2);

            if (presentationMode) {
                gr2.setColor(ColorScheme.getSelected().getColor(ColorKey.MAIN));
                gr2.drawString(Lang.get("menu_presentationMode"), 4, getHeight() - 4);
            }

            gr2.transform(transform);

            long time = System.currentTimeMillis();
            getCircuitOrShallowCopy().drawTo(gr, highLighted, highLightStyle, modelSync, presentationMode);
            time = System.currentTimeMillis() - time;

            boolean scaleHasChanged = lastScaleX != scaleX;
            if (time > 500 && !scaleHasChanged) antiAlias = false;
            if (time < 50) antiAlias = true;

            //System.out.println("repaint: " + time + "ms, "+scaleHasChanged);

            graphicHasChangedFlag = false;
        }

        g.drawImage(buffer, 0, 0, null);

        Graphics2D gr2 = (Graphics2D) g;
        AffineTransform oldTrans = gr2.getTransform();
        gr2.transform(transform);
        GraphicSwing gr = new GraphicSwing(gr2, (int) (2 / scaleX));
        gr.enableAntiAlias(activeMouseController.drawables() < 200);
        // Draw the persistent selection (click-to-select) before the
        // active mouse controller's overlay so move/wire previews stay on
        // top of the selection outline.
        if (activeMouseController == mouseNormal && hasSelection())
            drawSelection(gr);
        activeMouseController.drawTo(gr);
        gr2.setTransform(oldTrans);
        drawWireOverlay(gr2);
        drawHoveredPinOverlay(gr2);

        lastScaleX = scaleX;
    }

    private double getPinSnapRadius(boolean wiringMode) {
        if (wiringMode) {
            return de.neemann.digital.gui.modern.ModernUI.isTouchMode() ? SIZE * 1.15 : SIZE * 0.85;
        }
        return de.neemann.digital.gui.modern.ModernUI.isTouchMode() ? SIZE * 1.05 : SIZE * 0.75;
    }

    private Vector getActiveWireStartPos() {
        if (activeMouseController == mouseWireRect) {
            return mouseWireRect.initialPos;
        }
        if (activeMouseController == mouseWireDiag && mouseWireDiag.wire != null) {
            return mouseWireDiag.wire.p1;
        }
        if (activeMouseController == mouseDragWireEnd) {
            return mouseDragWireEnd.anchorPos;
        }
        return null;
    }

    private Vector getActiveWireEndPos() {
        if (activeMouseController == mouseWireRect) {
            return mouseWireRect.lastPosition;
        }
        if (activeMouseController == mouseWireDiag && mouseWireDiag.wire != null) {
            return mouseWireDiag.wire.p2;
        }
        if (activeMouseController == mouseDragWireEnd) {
            return mouseDragWireEnd.movingPos;
        }
        return null;
    }

    /**
     * Finds the strictly closest pin (by Euclidean distance) within the magnetic snap
     * radius. On dense multi-pin chips, uses a tighter radius inside the chip body so
     * clicking the chip body/labels still selects or drags the chip, while keeping a
     * comfortable magnetic capture zone outside the pins. During wiring, excludes the
     * active start pin so dragging toward an adjacent chip pin won't pull back.
     */
    private Pin findBestNearPin(Vector pos, boolean wiringMode, Vector excludePos) {
        if (pos == null) return null;
        double outerRadius = getPinSnapRadius(wiringMode);
        double innerRadius = wiringMode ? outerRadius : SIZE * 0.45;
        int bboxPad = (int) Math.ceil(outerRadius) + SIZE;
        Circuit circuit = getCircuitOrShallowCopy();

        Pin bestPin = null;
        double bestDistSq = Double.MAX_VALUE;

        for (VisualElement el : circuit.getElements()) {
            GraphicMinMax mm = el.getMinMax(false);
            if (mm == null || mm.getMin() == null || mm.getMax() == null) continue;
            if (pos.x < mm.getMin().x - bboxPad || pos.x > mm.getMax().x + bboxPad
                    || pos.y < mm.getMin().y - bboxPad || pos.y > mm.getMax().y + bboxPad) {
                continue;
            }
            boolean insideBody = !wiringMode && el.matches(pos, false);
            double maxR = insideBody ? innerRadius : outerRadius;
            double maxRSq = maxR * maxR;
            for (Pin p : el.getPins()) {
                Vector pPos = p.getPos();
                if (excludePos != null && pPos.equals(excludePos)) {
                    continue;
                }
                double dx = pos.x - pPos.x;
                double dy = pos.y - pPos.y;
                double distSq = dx * dx + dy * dy;
                if (distSq <= maxRSq && distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestPin = p;
                }
            }
        }
        return bestPin;
    }

    private Vector findNearPinPos(Vector pos) {
        Pin pin = findBestNearPin(pos, false, null);
        return pin != null ? pin.getPos() : null;
    }

    private Vector snapPointOnWire(Wire w, Vector pos) {
        if (w == null) return raster(pos);
        Vector r = raster(pos);
        if (w.p1.y == w.p2.y) {
            int minX = Math.min(w.p1.x, w.p2.x);
            int maxX = Math.max(w.p1.x, w.p2.x);
            return new Vector(Math.max(minX, Math.min(maxX, r.x)), w.p1.y);
        }
        if (w.p1.x == w.p2.x) {
            int minY = Math.min(w.p1.y, w.p2.y);
            int maxY = Math.max(w.p1.y, w.p2.y);
            return new Vector(w.p1.x, Math.max(minY, Math.min(maxY, r.y)));
        }
        if (w.isPosOnWire(r)) {
            return r;
        }
        return pos.sub(w.p1).len() <= pos.sub(w.p2).len() ? new Vector(w.p1) : new Vector(w.p2);
    }

    private boolean isDanglingWireEnd(Wire wire, Vector endpoint) {
        if (wire == null || endpoint == null) return false;
        Circuit c = getCircuit();
        if (c.isPinPos(endpoint)) return false;
        for (Wire other : c.getWires()) {
            if (other != wire && other.isPosOnWire(endpoint)) {
                return false;
            }
        }
        return true;
    }

    private Vector snapWirePos(Vector rawPos) {
        Vector startPos = getActiveWireStartPos();
        Pin pin = findBestNearPin(rawPos, true, startPos);
        if (pin != null) {
            return pin.getPos();
        }
        Circuit obstacleCircuit = getCircuitOrShallowCopy();
        Wire w = obstacleCircuit.getWireAt(rawPos, (int) Math.round(SIZE * 0.6));
        if (w != null) {
            Vector onWire = snapPointOnWire(w, rawPos);
            if (startPos == null || !onWire.equals(startPos)) {
                return onWire;
            }
        }
        return CircuitAutoRouter.pushOutsideElements(obstacleCircuit, rawPos);
    }

    private int getPinRingRadius() {
        return Math.max(5, Math.min(8, (int) Math.round(SIZE * 0.36 * transform.getScaleX())));
    }

    private void setWiringStatus(String zh, String en) {
        if (parent != null) {
            parent.setStatus(de.neemann.digital.gui.modern.ModernUI.words(zh, en));
        }
    }

    private boolean isWiringController() {
        return activeMouseController == mouseWireRect
                || activeMouseController == mouseWireDiag
                || activeMouseController == mouseDragWireEnd;
    }

    private void drawWireOverlay(Graphics2D g) {
        if (presentationMode) return;
        boolean dark = de.neemann.digital.gui.modern.ModernUI.isDarkAppearance();
        Color accent = dark ? new Color(0x0A84FF) : new Color(0x2563EB);

        // Draw draggable endpoint handles on selected wires in normal mode
        if (activeMouseController == mouseNormal && !selectedWires.isEmpty()) {
            Graphics2D g2 = (Graphics2D) g.create();
            de.neemann.digital.gui.modern.ModernUI.applyQualityRenderingHints(g2);
            Color fill = dark ? new Color(0x1E1E24) : Color.WHITE;
            int hr = 5;
            for (Wire w : selectedWires) {
                Point p1 = transform(w.p1);
                Point p2 = transform(w.p2);
                g2.setColor(fill);
                g2.fillOval(p1.x - hr, p1.y - hr, hr * 2, hr * 2);
                g2.fillOval(p2.x - hr, p2.y - hr, hr * 2, hr * 2);
                g2.setColor(accent);
                g2.setStroke(new BasicStroke(2f));
                g2.drawOval(p1.x - hr, p1.y - hr, hr * 2, hr * 2);
                g2.drawOval(p2.x - hr, p2.y - hr, hr * 2, hr * 2);
            }
            g2.dispose();
            return;
        }

        Vector startPos = getActiveWireStartPos();
        Vector endPos = getActiveWireEndPos();
        if (startPos == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        de.neemann.digital.gui.modern.ModernUI.applyQualityRenderingHints(g2);
        int r = getPinRingRadius();

        Point sp = transform(startPos);
        g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 72));
        g2.fillOval(sp.x - 6, sp.y - 6, 12, 12);
        g2.setColor(accent);
        g2.fillOval(sp.x - 3, sp.y - 3, 6, 6);

        if (endPos != null && !endPos.equals(startPos)) {
            Point ep = transform(endPos);
            Circuit c = getCircuitOrShallowCopy();
            boolean validTarget = c.isPinPos(endPos) || c.isWireAt(endPos);
            if (validTarget) {
                Color snapGreen = dark ? new Color(0x34D399) : new Color(0x10B981);
                g2.setColor(new Color(snapGreen.getRed(), snapGreen.getGreen(), snapGreen.getBlue(), 64));
                g2.fillOval(ep.x - r - 2, ep.y - r - 2, (r + 2) * 2, (r + 2) * 2);
                g2.setColor(snapGreen);
                g2.setStroke(new BasicStroke(2f));
                g2.drawOval(ep.x - r, ep.y - r, r * 2, r * 2);
                g2.fillOval(ep.x - 3, ep.y - 3, 6, 6);
            } else {
                g2.setColor(accent);
                g2.fillOval(ep.x - 3, ep.y - 3, 6, 6);
            }
        }
        g2.dispose();
    }

    private void drawHoveredPinOverlay(Graphics2D g) {
        if (presentationMode) return;
        if (activeMouseController != mouseNormal && !isWiringController()) return;

        if (hoveredPin == null || hoveredPinPos == null) {
            if (activeMouseController == mouseNormal && hoveredWirePos != null) {
                Point wp = transform(hoveredWirePos);
                Graphics2D g2 = (Graphics2D) g.create();
                de.neemann.digital.gui.modern.ModernUI.applyQualityRenderingHints(g2);
                Color accent = de.neemann.digital.gui.modern.ModernUI.isDarkAppearance()
                        ? new Color(0x0A84FF) : new Color(0x2563EB);
                int r = Math.max(4, getPinRingRadius() - 1);
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 56));
                g2.fillOval(wp.x - r - 2, wp.y - r - 2, (r + 2) * 2, (r + 2) * 2);
                g2.setColor(accent);
                g2.setStroke(new BasicStroke(1.5f));
                g2.drawOval(wp.x - r, wp.y - r, r * 2, r * 2);
                g2.fillOval(wp.x - 2, wp.y - 2, 4, 4);
                g2.dispose();
            }
            return;
        }

        Point sp = transform(hoveredPinPos);
        Graphics2D g2 = (Graphics2D) g.create();
        de.neemann.digital.gui.modern.ModernUI.applyQualityRenderingHints(g2);
        boolean dark = de.neemann.digital.gui.modern.ModernUI.isDarkAppearance();
        boolean wiring = isWiringController();
        Vector endPos = wiring ? getActiveWireEndPos() : null;
        boolean snappedTarget = wiring && endPos != null && endPos.equals(hoveredPinPos)
                && !hoveredPinPos.equals(getActiveWireStartPos());
        Color accent = snappedTarget
                ? (dark ? new Color(0x34D399) : new Color(0x10B981))
                : (dark ? new Color(0x0A84FF) : new Color(0x2563EB));
        if (!snappedTarget) {
            int r = getPinRingRadius();
            g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 64));
            g2.fillOval(sp.x - r - 2, sp.y - r - 2, (r + 2) * 2, (r + 2) * 2);
            g2.setColor(accent);
            g2.setStroke(new BasicStroke(2f));
            g2.drawOval(sp.x - r, sp.y - r, r * 2, r * 2);
        }

        String name = hoveredPin.getName();
        if (name != null && !name.isEmpty()) {
            String pinNum = hoveredPin.getPinNumber();
            String label = (pinNum != null && !pinNum.isEmpty()) ? (name + " #" + pinNum) : name;
            g2.setFont(getFont().deriveFont(Font.BOLD, de.neemann.digital.gui.modern.ModernUI.scaledFont(11f)));
            FontMetrics fm = g2.getFontMetrics();
            int tw = fm.stringWidth(label);
            int th = fm.getHeight();
            int px = Math.max(6, Math.min(getWidth() - tw - 20, sp.x + 12));
            int py = Math.max(6, sp.y - th - 10);
            g2.setColor(de.neemann.digital.gui.modern.ModernUI.tooltipColor());
            g2.fillRoundRect(px, py, tw + 12, th + 6, 8, 8);
            g2.setColor(accent);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(px, py, tw + 12, th + 6, 8, 8);
            g2.setColor(de.neemann.digital.gui.modern.ModernUI.ink());
            g2.drawString(label, px + 6, py + fm.getAscent() + 3);
        }
        g2.dispose();
    }

    private void updateHoveredPin(MouseEvent e) {
        if (presentationMode || (activeMouseController != mouseNormal && !isWiringController())) {
            if (hoveredPin != null || hoveredWirePos != null) {
                hoveredPin = null;
                hoveredPinPos = null;
                hoveredWirePos = null;
                repaint();
            }
            return;
        }
        boolean wiring = isWiringController();
        Vector pos = getPosVector(e);
        Pin found = findBestNearPin(pos, wiring, wiring ? getActiveWireStartPos() : null);
        Vector foundPos = found != null ? found.getPos() : null;
        Vector foundWirePos = null;
        if (found == null && activeMouseController == mouseNormal && !isLocked()) {
            Circuit circuit = getCircuitOrShallowCopy();
            if (circuit.getElementAt(pos, false) == null) {
                Wire w = circuit.getWireAt(pos, SIZE2);
                if (w != null && !selectedWires.contains(w)) {
                    foundWirePos = snapPointOnWire(w, pos);
                }
            }
        }
        if (found != hoveredPin
                || !Objects.equals(foundPos, hoveredPinPos)
                || !Objects.equals(foundWirePos, hoveredWirePos)) {
            hoveredPin = found;
            hoveredPinPos = foundPos;
            hoveredWirePos = foundWirePos;
            repaint();
        }
    }

    private void drawGrid(Graphics2D gr2) {
        Vector g1 = raster(getPosVector(0, 0));
        Point2D p1 = new Point2D.Double();
        transform.transform(new Point(g1.x, g1.y), p1);

        Vector g2 = raster(getPosVector(getWidth(), getHeight()));
        Point2D p2 = new Point2D.Double();
        transform.transform(new Point(g2.x, g2.y), p2);

        int cx = (g2.x - g1.x) / SIZE;
        int cy = (g2.y - g1.y) / SIZE;

        if (cx == 0 || cy == 0) return;

        float screenScaling = Screen.getInstance().getScaling();
        double delta = transform.getScaleX() * 2 * screenScaling;
        double min = 2 * screenScaling;
        if (delta < min) delta = min;
        double max = 8 * screenScaling;
        if (delta > max) delta = max;
        double sub = delta / 2.0;

        gr2.setColor(ColorScheme.getSelected().getColor(ColorKey.GRID));
        for (int x = 0; x <= cx; x++) {
            double xx = p1.getX() + (p2.getX() - p1.getX()) * x / cx - sub;
            for (int y = 0; y <= cy; y++) {
                double yy = p1.getY() + (p2.getY() - p1.getY()) * y / cy - sub;
                gr2.fill(new Rectangle2D.Double(xx, yy, delta, delta));
            }
        }

        if (getCircuit().getAttributes().get(Keys.IS_GENERIC)) {
            double dx = (p2.getX() - p1.getX()) / cx / 2;
            double dy = (p2.getY() - p1.getY()) / cy / 2;

            Point2D.Double origin = new Point2D.Double();
            transform.transform(new Point(0, 0), origin);
            gr2.drawOval((int) (origin.getX() - dy), (int) (origin.getY() - dy), (int) (dx * 2), (int) (dy * 2));
        }
    }

    /**
     * Transforms a circuit coordinate to a screen coordinate relative to this component.
     *
     * @param pos the circuit position
     * @return the screen coordinate relative to this component
     */
    public Point transform(Vector pos) {
        Point p = new Point();
        transform.transform(new Point(pos.x, pos.y), p);
        return p;
    }

    @Override
    public void hasChanged() {
        graphicHasChanged();
        enableUndoRedo();
        notifySelectionListeners();
    }

    private Vector getPosVector(MouseEvent e) {
        return getPosVector(e.getX(), e.getY());
    }

    private Vector getPosVector(int x, int y) {
        try {
            Point2D.Float p = new Point2D.Float();
            transform.inverseTransform(new Point(x, y), p);
            return new Vector((int) Math.round(p.getX()), (int) Math.round(p.getY()));
        } catch (NoninvertibleTransformException e1) {
            throw new RuntimeException(e1);
        }
    }

    /**
     * rounds the given vector to the raster
     *
     * @param pos the vector
     * @return pos round to raster
     */
    public static Vector raster(Vector pos) {
        return new Vector((int) Math.round((double) pos.x / SIZE) * SIZE,
                (int) Math.round((double) pos.y / SIZE) * SIZE);
    }

    /**
     * rounds the given vector to the raster in minimized circuit shapes
     *
     * @param pos       the vector
     * @param minRaster if set to false the given values is returned
     * @return pos round to raster
     */
    public static Vector toMinRaster(Vector pos, boolean minRaster) {
        if (!minRaster)
            return pos;
        final int s = SIZE * 2;
        return new Vector((int) Math.round((double) pos.x / s) * s,
                (int) Math.round((double) pos.y / s) * s);
    }

    /**
     * @return the circuit used
     */
    public Circuit getCircuit() {
        return undoManager.getActual();
    }

    /**
     * Returns the used circuit or the shallow copy if available
     *
     * @return the circuit shown
     */
    public Circuit getCircuitOrShallowCopy() {
        if (shallowCopy != null)
            return shallowCopy;
        else
            return undoManager.getActual();
    }

    /**
     * Sets a circuit to this component
     *
     * @param circuit the circuit
     */
    public UndoManager<Circuit> getUndoManager() {
        return undoManager;
    }

    public void setUndoManager(UndoManager<Circuit> newManager) {
        if (newManager == null || newManager == this.undoManager) return;
        clearSelection();
        this.undoManager.removedListener(this);
        for (ChangedListener l : externalListeners) {
            this.undoManager.removedListener(l);
        }
        this.undoManager = newManager;
        this.undoManager.removedListener(this);
        this.undoManager.addListener(this);
        for (ChangedListener l : externalListeners) {
            this.undoManager.removedListener(l);
            this.undoManager.addListener(l);
        }
        toolTipNetList = null;
        enableUndoRedo();
        if (circuitScrollPanel != null)
            circuitScrollPanel.sizeChanged();
        setModeAndReset(false, SyncAccess.NOSYNC);
        graphicHasChanged();
        notifySelectionListeners();
    }

    public AffineTransform getTransform() {
        return new AffineTransform(transform);
    }

    public void setTransform(AffineTransform newTrans, boolean manualScale) {
        if (newTrans != null) {
            this.transform = new AffineTransform(newTrans);
            this.isManualScale = manualScale;
            if (circuitScrollPanel != null)
                circuitScrollPanel.transformChanged(transform);
            updateStatusSummary();
            graphicHasChanged();
        }
    }

    public void centerOn(VisualElement element) {
        if (element == null || getWidth() <= 0 || getHeight() <= 0) return;
        GraphicMinMax mm = element.getMinMax(false);
        Vector center = (mm != null && mm.getMin() != null && mm.getMax() != null)
                ? mm.getMin().add(mm.getMax()).div(2)
                : element.getPos();
        double s = Math.max(0.75, Math.min(2.5, transform.getScaleX()));
        AffineTransform next = new AffineTransform();
        next.setToScale(s, s);
        next.translate(-center.x, -center.y);
        next.translate((getWidth() / 2.0) / s, (getHeight() / 2.0) / s);
        transform = next;
        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        updateStatusSummary();
        graphicHasChanged();
    }

    public void editElementAttributes(VisualElement element) {
        if (element == null) return;
        Point screenPt = transform(element.getPos());
        MouseEvent synthetic = new MouseEvent(this, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, screenPt.x, screenPt.y, 1, false);
        editAttributes(element, synthetic);
    }

    public void editSelectedGroup() {
        if (!selectedElements.isEmpty())
            editGroup(selectedElements);
    }

    private void showContextMenu(MouseEvent e) {
        Vector p = getPosVector(e);
        SearchResult sel = getVisualElement(p, true);
        VisualElement ve = sel.getVisualElement();
        Wire wire = ve == null ? getCircuit().getWireAt(p, SIZE2) : null;
        JPopupMenu menu = new JPopupMenu();
        boolean locked = isLocked();

        if (ve != null) {
            if (!selectedElements.contains(ve)) setSelection(ve);
            if (selectedElements.size() > 1) {
                JMenuItem groupEdit = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("批量编辑属性…", "Edit Group Properties…"));
                groupEdit.setEnabled(!locked);
                groupEdit.addActionListener(ev -> editGroup(selectedElements));
                menu.add(groupEdit);
            } else {
                JMenuItem props = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("编辑属性…", "Properties…"));
                props.addActionListener(ev -> editAttributes(ve, e));
                menu.add(props);

                try {
                    ArrayList<Key> keys = getAttributeList(ve);
                    Key<String> renameKey = keys.contains(Keys.LABEL) ? Keys.LABEL
                            : (keys.contains(Keys.NETNAME) ? Keys.NETNAME : null);
                    if (renameKey != null && !locked) {
                        JMenuItem rename = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("重命名标签…", "Rename Label…"));
                        rename.addActionListener(ev -> {
                            String cur = ve.getElementAttributes().get(renameKey);
                            String next = JOptionPane.showInputDialog(parent,
                                    renameKey.getName(), cur != null ? cur : "");
                            if (next != null && !next.equals(cur)) {
                                modify(new ModifyAttribute<>(ve, renameKey, next));
                            }
                        });
                        menu.add(rename);
                    }
                } catch (ElementNotFoundException ignored) {
                }
            }
            menu.addSeparator();
            JMenuItem rot = new JMenuItem(Lang.get("menu_rotate") + " (R)");
            rot.setEnabled(!locked);
            rot.addActionListener(ev -> activeMouseController.rotate());
            menu.add(rot);

            JMenuItem copy = new JMenuItem(Lang.get("menu_copy"));
            copy.addActionListener(ev -> copyAction.actionPerformed(ev));
            menu.add(copy);

            JMenuItem cut = new JMenuItem(Lang.get("menu_cut"));
            cut.setEnabled(!locked);
            cut.addActionListener(ev -> cutAction.actionPerformed(ev));
            menu.add(cut);

            JMenuItem dup = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("克隆", "Duplicate"));
            dup.setEnabled(!locked);
            dup.addActionListener(ev -> {
                ArrayList<Movable> els = getSelectedElements(shapeFactory);
                if (els != null) {
                    ArrayList<Movable> copies = new ArrayList<>();
                    for (Movable m : els) {
                        if (m instanceof Wire w2) copies.add(new Wire(w2));
                        else if (m instanceof VisualElement v2) copies.add(new VisualElement(v2));
                    }
                    setPartsToInsert(copies, p);
                }
            });
            menu.add(dup);
            menu.addSeparator();
            JMenuItem del = new JMenuItem(Lang.get("menu_delete"));
            del.setEnabled(!locked);
            del.addActionListener(ev -> deleteSelection());
            menu.add(del);
        } else if (wire != null) {
            if (!selectedWires.contains(wire)) setSelection(wire);
            JMenuItem branch = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("从此处引出分支导线", "Branch Wire from Here"));
            branch.setEnabled(!locked);
            branch.addActionListener(ev -> {
                clearSelection();
                mouseWireRect.activate(snapPointOnWire(wire, p));
            });
            menu.add(branch);
            JMenuItem split = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("分割导线 (S)", "Split Wire (S)"));
            split.setEnabled(!locked);
            split.addActionListener(ev -> mouseWireSplit.activate(wire, p));
            menu.add(split);
            JMenuItem del = new JMenuItem(Lang.get("menu_delete"));
            del.setEnabled(!locked);
            del.addActionListener(ev -> deleteSelection());
            menu.add(del);
        } else {
            JMenuItem paste = new JMenuItem(Lang.get("menu_paste"));
            paste.setEnabled(!locked);
            paste.addActionListener(ev -> pasteAction.actionPerformed(ev));
            menu.add(paste);

            JMenuItem selAll = new JMenuItem(de.neemann.digital.gui.modern.ModernUI.words("全选", "Select All"));
            selAll.addActionListener(ev -> selectAll());
            menu.add(selAll);
            menu.addSeparator();

            JMenuItem fit = new JMenuItem(Lang.get("menu_maximize"));
            fit.addActionListener(ev -> fitCircuit());
            menu.add(fit);
            JMenuItem zin = new JMenuItem(Lang.get("menu_zoomIn"));
            zin.addActionListener(ev -> scaleCircuit(1 / 0.9));
            menu.add(zin);
            JMenuItem zout = new JMenuItem(Lang.get("menu_zoomOut"));
            zout.addActionListener(ev -> scaleCircuit(0.9));
            menu.add(zout);
            menu.addSeparator();

            JMenuItem cAttr = new JMenuItem(Lang.get("menu_editAttributes"));
            cAttr.addActionListener(ev -> editCircuitAttributes());
            menu.add(cAttr);
        }
        menu.show(this, e.getX(), e.getY());
    }

    public void setCircuit(Circuit circuit) {
        clearSelection();
        undoManager.setInitial(circuit);
        undoAction.setEnabled(false);
        redoAction.setEnabled(false);

        toolTipNetList = null;

        if (circuitScrollPanel != null)
            circuitScrollPanel.sizeChanged();
        fitCircuit();
        setModeAndReset(false, SyncAccess.NOSYNC);
    }

    /**
     * maximizes the circuit shown
     */
    public void fitCircuit() {
        GraphicMinMax gr = new GraphicMinMax();
        getCircuitOrShallowCopy().drawTo(gr, presentationMode);

        AffineTransform newTrans = new AffineTransform();
        if (gr.getMin() != null && getWidth() != 0 && getHeight() != 0) {
            Vector delta = gr.getMax().sub(gr.getMin());
            int pad = circuitScrollPanel != null ? circuitScrollPanel.getBarWidth() : 0;
            double sx = ((double) getWidth() - pad) / (delta.x + SIZE * 2);
            double sy = ((double) getHeight() - pad) / (delta.y + SIZE * 2);
            double s = Math.min(sx, sy);


            newTrans.setToScale(s, s);  // set Scaling

            Vector center = gr.getMin().add(gr.getMax()).div(2);
            newTrans.translate(-center.x, -center.y);  // move drawing center to (0,0)

            Vector dif = new Vector(getWidth(), getHeight()).div(2);
            newTrans.translate(dif.x / s, dif.y / s);  // move drawing center to frame center
            isManualScale = false;
        } else {
            isManualScale = true;
        }
        if (!newTrans.equals(transform)) {
            transform = newTrans;
            if (circuitScrollPanel != null)
                circuitScrollPanel.transformChanged(transform);
            updateStatusSummary();
            graphicHasChanged();
        }
    }

    /**
     * scales the circuit
     *
     * @param f factor to scale
     */
    public void scaleCircuit(double f) {
        if (scalingValid(f)) {
            Vector dif = getPosVector(getWidth() / 2, getHeight() / 2);
            transform.translate(dif.x, dif.y);
            transform.scale(f, f);
            transform.translate(-dif.x, -dif.y);
            isManualScale = true;
            if (circuitScrollPanel != null)
                circuitScrollPanel.transformChanged(transform);
            updateStatusSummary();
            graphicHasChanged();
        }
    }

    private boolean scalingValid(double f) {
        if (transform.getScaleX() > MAX_SCALE && f > 1)
            return false;
        if (transform.getScaleX() < MIN_SCALE && f < 1)
            return false;
        return true;
    }

    /**
     * sets the scale of the circuit
     *
     * @param f factor to scale
     */
    public void setScale(float f) {
        Vector origin = getPosVector(getWidth() / 2, getHeight() / 2);
        transform.setToScale(f, f);
        VectorInterface tr = new Vector(getWidth() / 2, getHeight() / 2).mul(1 / f).sub(origin);
        transform.translate(tr.getXFloat(), tr.getYFloat());

        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        updateStatusSummary();
        graphicHasChanged();
    }

    /**
     * Translates the circuit.
     *
     * @param dx x movement
     * @param dy y movement
     */
    public void translateCircuit(int dx, int dy) {
        transform.translate(dx, dy);
        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        graphicHasChanged();
    }

    /**
     * Translates the circuit.
     *
     * @param x x position
     */
    void translateCircuitToX(double x) {
        double[] matrix = new double[6];
        transform.getMatrix(matrix);
        matrix[4] = x;
        transform = new AffineTransform(matrix);
        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        graphicHasChanged();
    }

    /**
     * Translates the circuit.
     *
     * @param y y position
     */
    void translateCircuitToY(double y) {
        double[] matrix = new double[6];
        transform.getMatrix(matrix);
        matrix[5] = y;
        transform = new AffineTransform(matrix);
        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        graphicHasChanged();
    }

    private void editAttributes(VisualElement element, MouseEvent e) {
        try {
            ArrayList<Key> list = getAttributeList(element);
            if (list.size() > 0) {
                ElementTypeDescription elementType = library.getElementType(element.getElementName());

                if (elementType instanceof ElementTypeDescriptionCustom) {
                    ElementTypeDescriptionCustom customDescr = (ElementTypeDescriptionCustom) elementType;
                    if (customDescr.isGeneric()) {
                        if (element.getElementAttributes().get(Keys.GENERIC).isEmpty()) {
                            try {
                                element.getElementAttributes().set(Keys.GENERIC, customDescr.getDeclarationDefault());
                            } catch (NodeException ex) {
                                new ErrorMessage(Lang.get("msg_errParsingGenerics")).addCause(ex).show(CircuitComponent.this);
                            }
                        }
                    }
                }

                if (getCircuit().getAttributes().get(Keys.IS_GENERIC)) {
                    if (elementType == GenericInitCode.DESCRIPTION || elementType == TestCaseElement.DESCRIPTION) {
                        if (element.getElementAttributes().get(Keys.GENERIC).isEmpty()) {
                            try {
                                element.getElementAttributes().set(Keys.GENERIC, ElementTypeDescriptionCustom.createDeclarationDefault(getCircuit()));
                            } catch (NodeException ex) {
                                new ErrorMessage(Lang.get("msg_errParsingGenerics")).addCause(ex).show(CircuitComponent.this);
                            }
                        }
                    }
                }

                Point p = new Point(e.getX(), e.getY());
                SwingUtilities.convertPointToScreen(p, CircuitComponent.this);
                AttributeDialog attributeDialog = new AttributeDialog(parent, p, list, element.getElementAttributes())
                        .setDialogTitle(elementType.getTranslatedName())
                        .setVisualElement(element);
                if (elementType instanceof ElementTypeDescriptionCustom) {
                    attributeDialog.addButton(Lang.get("attr_openCircuitLabel"), new ToolTipAction(Lang.get("attr_openCircuit")) {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            attributeDialog.dispose();
                            new Main.MainBuilder()
                                    .setParent(parent)
                                    .setFileToOpen(((ElementTypeDescriptionCustom) elementType).getFile())
                                    .setLibrary(library)
                                    .denyMostFileActions()
                                    .setPresentationMode(presentationMode)
                                    .keepPrefMainFile()
                                    .openLater();
                        }
                    }.setToolTip(Lang.get("attr_openCircuit_tt")));
                }
                if ((elementType == GenericInitCode.DESCRIPTION || elementType == GenericCode.DESCRIPTION) && getCircuit().getAttributes().get(Keys.IS_GENERIC)) {
                    attributeDialog.addButton(Lang.get("attr_createConcreteCircuitLabel"), new ToolTipAction(Lang.get("attr_createConcreteCircuit")) {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            try {
                                attributeDialog.fireOk();
                                ElementAttributes modified = attributeDialog.getModifiedAttributes();
                                if (modified != null && !isLocked() && !modified.equals(element.getElementAttributes())) {
                                    Modification<Circuit> mod = new ModifyAttributes(element, modified);
                                    modify(checkNetRename(element, modified, mod));
                                }

                                ElementAttributes attr = null;
                                if (elementType == GenericInitCode.DESCRIPTION)
                                    attr = element.getElementAttributes();

                                Circuit concreteCircuit = new ResolveGenerics(getCircuit(), library)
                                        .resolveCircuit(attr)
                                        .cleanupConcreteCircuit()
                                        .getCircuit();

                                new Main.MainBuilder()
                                        .setParent(parent)
                                        .setCircuit(concreteCircuit)
                                        .setLibrary(library)
                                        .denyMostFileActions()
                                        .keepPrefMainFile()
                                        .openLater();
                            } catch (NodeException | ElementNotFoundException | Editor.EditorParseException ex) {
                                new ErrorMessage(Lang.get("attr_createConcreteCircuitErr")).addCause(ex).show(parent);
                            }
                        }
                    }.setToolTip(Lang.get("attr_createConcreteCircuit_tt")));
                }
                attributeDialog.addButton(new ToolTipAction(Lang.get("attr_help")) {
                    @Override
                    public void actionPerformed(ActionEvent actionEvent) {
                        try {
                            attributeDialog.dispose();
                            new ElementHelpDialog(
                                    attributeDialog.getDialogParent(),
                                    elementType,
                                    element.getElementAttributes(),
                                    getCircuit().getAttributes().get(Keys.IS_GENERIC)).setVisible(true);
                        } catch (PinException | NodeException e1) {
                            new ErrorMessage(Lang.get("msg_creatingHelp")).addCause(e1).show(CircuitComponent.this);
                        }
                    }
                }.setToolTip(Lang.get("attr_help_tt")));

                boolean locked = isLocked();
                if (isLocked())
                    attributeDialog.disableOk();

                ElementAttributes modified = attributeDialog.showDialog();
                if (elementType == Tunnel.DESCRIPTION) {
                    if (modified != null && modified.contains(Keys.NETNAME))
                        lastUsedTunnelName = modified.get(Keys.NETNAME);
                }
                if (modified != null && !locked) {
                    Modification<Circuit> mod = new ModifyAttributes(element, modified);
                    modify(checkNetRename(element, modified, mod));
                }
            }
        } catch (ElementNotFoundException ex) {
            // do nothing if element not found!
        }
    }

    private Modification<Circuit> checkNetRename(VisualElement element, ElementAttributes modified, Modification<Circuit> mod) {
        String oldName = element.getElementAttributes().get(Keys.NETNAME);
        if (element.equalsDescription(Tunnel.DESCRIPTION)
                && modified.contains(Keys.NETNAME)
                && !modified.get(Keys.NETNAME).equals(oldName)
                && !oldName.isEmpty()) {

            List<VisualElement> others = getCircuit().getElements(el -> el != element
                    && el.equalsDescription(Tunnel.DESCRIPTION)
                    && el.getElementAttributes().get(Keys.NETNAME).equals(oldName));

            if (others.size() > 0) {
                String newName = modified.get(Keys.NETNAME);
                if (Settings.getInstance().get(Keys.SETTINGS_SHOW_TUNNEL_RENAME_DIALOG)) {
                    int res = JOptionPane.showConfirmDialog(this,
                            new LineBreaker().toHTML().preserveContainedLineBreaks().breakLines(Lang.get("msg_renameNet_N_OLD_NEW", others.size(), oldName, newName)),
                            Lang.get("msg_renameNet"),
                            JOptionPane.YES_NO_OPTION);
                    if (res == JOptionPane.YES_OPTION) {
                        Modifications.Builder<Circuit> b =
                                new Modifications.Builder<Circuit>(Lang.get("msg_renameNet")).add(mod);
                        for (VisualElement o : others)
                            b.add(new ModifyAttribute<>(o, Keys.NETNAME, newName));
                        return b.build();
                    }
                }
            }
        }
        return mod;
    }

    @Override
    public void libraryChanged(LibraryNode node) {
        getCircuit().clearState();
        graphicHasChangedFlag = true;
        repaint();
    }

    /**
     * @return returns true if this circuit is locked
     */
    public boolean isLocked() {
        final boolean locked = getCircuit().getAttributes().get(Keys.LOCKED_MODE);
        if (locked && !lockMessageShown) {
            String message = Lang.get("msg_isLocked",
                    Lang.get("menu_edit"),
                    Lang.get("menu_editAttributes"),
                    Lang.get("key_lockedMode"));
            SwingUtilities.invokeLater(new ErrorMessage(message).setComponent(this));
            lockMessageShown = true;
        }
        return locked;
    }

    /**
     * @return undo action
     */
    public ToolTipAction getUndoAction() {
        return undoAction;
    }

    /**
     * @return redo action
     */
    public ToolTipAction getRedoAction() {
        return redoAction;
    }

    /**
     * Makes current input values to the default values
     */
    public void currentToDefault() {
        if (!isLocked()) {
            Modifications.Builder<Circuit> builder = new Modifications.Builder<>(Lang.get("menu_actualToDefault"));

            Circuit circuit = getCircuitOrShallowCopy();
            for (VisualElement ve : circuit.getElements())
                if (ve.equalsDescription(In.DESCRIPTION)) {
                    ObservableValue ov = ((InputShape) ve.getShape()).getObservableValue();
                    if (ov != null) {
                        InValue newValue = new InValue(ov);
                        InValue oldValue = ve.getElementAttributes().get(Keys.INPUT_DEFAULT);
                        if (!newValue.equals(oldValue))
                            builder.add(new ModifyAttribute<>(ve, Keys.INPUT_DEFAULT, newValue));
                    }
                }
            modify(builder.build());
        }
    }

    /**
     * All fuses (diodes) are restored to "not programed" so that they are working again.
     */
    public void restoreAllFuses() {
        Modifications.Builder<Circuit> builder = new Modifications.Builder<>(Lang.get("menu_restoreAllFuses"));
        for (VisualElement ve : getCircuit().getElements())
            if (library.isProgrammable(ve.getElementName())) {
                if (ve.getElementAttributes().get(Keys.BLOWN))
                    builder.add(new ModifyAttribute<>(ve, Keys.BLOWN, false));
            }
        modify(builder.build());
    }

    /**
     * Label all inputs and outputs
     */
    public void labelPins() {
        LabelGenerator inGenerator = new LabelGenerator('A', 'B', 'C', 'D', 'E', 'F', 'G', 'H');
        LabelGenerator outGenerator = new LabelGenerator('Y', 'X', 'Z', 'U', 'V');

        Modifications.Builder<Circuit> builder = new Modifications.Builder<>(Lang.get("menu_labelPins"));
        for (VisualElement ve : getCircuit().getElements()) {
            if (ve.equalsDescription(In.DESCRIPTION) && ve.getElementAttributes().getLabel().length() == 0) {
                builder.add(new ModifyAttribute<>(ve, Keys.LABEL, inGenerator.createLabel()));
            } else if (ve.equalsDescription(Out.DESCRIPTION) && ve.getElementAttributes().getLabel().length() == 0) {
                builder.add(new ModifyAttribute<>(ve, Keys.LABEL, outGenerator.createLabel()));
            }
        }
        modify(builder.build());
    }

    private VisualElement getActualVisualElement() {
        if (activeMouseController instanceof MouseControllerMoveElement)
            mouseNormal.activate();

        VisualElement ve = null;
        if (activeMouseController instanceof MouseControllerNormal && lastMousePos != null) {
            Vector pos = getPosVector(lastMousePos.x, lastMousePos.y);
            ve = getCircuit().getElementAt(pos);
            if (ve == null)
                ve = getCircuit().getElementAt(pos, true);
        }
        return ve;
    }

    /**
     * @return the used element library
     */
    public ElementLibrary getLibrary() {
        return library;
    }

    private void editGroup(Vector min, Vector max) {
        ArrayList<VisualElement> matched = new ArrayList<>();
        for (VisualElement ve : getCircuit().getElements())
            if (ve.matches(min, max))
                matched.add(ve);
        editGroup(matched);
    }

    private void editGroup(Collection<VisualElement> elements) {
        if (!isLocked() && elements != null && !elements.isEmpty())
            try {
                ArrayList<Key> keyList = new ArrayList<>();
                ArrayList<VisualElement> elementList = new ArrayList<>();
                HashMap<Key, Boolean> useKeyMap = new HashMap<>();
                ElementAttributes attr = new ElementAttributes();
                for (VisualElement ve : elements) {
                    elementList.add(ve);
                    for (Key k : getAttributeList(ve)) {
                        if (k.isGroupEditAllowed()) {
                            if (keyList.contains(k)) {
                                if (!ve.getElementAttributes().get(k).equals(attr.get(k))) {
                                    useKeyMap.put(k, false);
                                }
                            } else {
                                keyList.add(k);
                                attr.set(k, ve.getElementAttributes().get(k));
                                useKeyMap.put(k, true);
                            }
                        }
                    }
                }

                if (keyList.size() > 0) {
                    AttributeDialog ad = new AttributeDialog(parent, null, keyList, attr, true);
                    for (Map.Entry<Key, Boolean> u : useKeyMap.entrySet())
                        ad.getCheckBoxes().get(u.getKey()).setSelected(u.getValue());
                    ElementAttributes mod = ad.showDialog();
                    if (ad.isOkPressed()) {
                        if (mod == null) mod = attr;

                        Modifications.Builder<Circuit> modBuilder = new Modifications.Builder<>(Lang.get("mod_groupEdit"));
                        for (Key key : keyList)
                            if (ad.getCheckBoxes().get(key).isSelected()) {
                                Object newVal = mod.get(key);
                                for (VisualElement ve : elementList) {
                                    if (getAttributeList(ve).contains(key)) {
                                        if (!ve.getElementAttributes().get(key).equals(newVal))
                                            modBuilder.add(new ModifyAttribute<>(ve, key, newVal));
                                    }
                                }
                            }
                        modify(modBuilder.build());
                    }
                }

            } catch (ElementNotFoundException e) {
                // Do nothing if an element is not in the library
            }
    }

    private ArrayList<Key> getAttributeList(VisualElement ve) throws ElementNotFoundException {
        ArrayList<Key> list = library.getElementType(ve.getElementName()).getAttributeList();
        if (getCircuit().getAttributes().get(Keys.IS_GENERIC) && !(list.contains(Keys.GENERIC) || list.contains(Keys.GENERICLARGE))) {
            list = new ArrayList<>(list);
            list.add(Keys.GENERIC);
        }
        return list;
    }

    /**
     * @return true if circuit is modified
     */
    public boolean isModified() {
        return undoManager.isModified();
    }

    /**
     * Adds a listener to the circuit.
     *
     * @param listener the listener to add
     */
    public void addListener(ChangedListener listener) {
        if (listener != null && listener != this && !externalListeners.contains(listener))
            externalListeners.add(listener);
        undoManager.addListener(listener);
    }

    /**
     * @return true is component is in manual scale mode
     */
    boolean isManualScale() {
        return isManualScale;
    }

    /**
     * Sets a copy to use temporarily to draw the circuit.
     * Used to visualize a created concrete circuit created from a generic one.
     *
     * @param circuit the circuit to use.
     */
    public void setCopy(Circuit circuit) {
        shallowCopy = circuit;
    }

    /**
     * Sets the hide tests flag
     *
     * @param presentationMode if true, tests are hidden
     */
    public void setPresentationMode(boolean presentationMode) {
        this.presentationMode = presentationMode;
        graphicHasChanged();
    }

    /**
     * @return the "tests are hidden" flag
     */
    public boolean getPresentationMode() {
        return presentationMode;
    }

    private final class PlusMinusAction extends ToolTipAction {
        private final int delta;

        private PlusMinusAction(int delta) {
            super("plusMinus");
            this.delta = delta;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (!isLocked()) {
                VisualElement ve = getActualVisualElement();
                if (ve != null) {
                    try {
                        if (library.getElementType(ve.getElementName()).hasAttribute(Keys.INPUT_COUNT)) {
                            int number = ve.getElementAttributes().get(Keys.INPUT_COUNT) + delta;
                            if (number >= Keys.INPUT_COUNT.getMin() && number <= Keys.INPUT_COUNT.getMax())
                                modify(new ModifyAttribute<>(ve, Keys.INPUT_COUNT, number));
                        } else if (ve.equalsDescription(Const.DESCRIPTION)) {
                            long v = ve.getElementAttributes().get(Keys.VALUE) + delta;
                            v &= Bits.mask(ve.getElementAttributes().getBits());
                            modify(new ModifyAttribute<>(ve, Keys.VALUE, v));
                        }
                    } catch (ElementNotFoundException e1) {
                        // do nothing on error
                    }
                }
            }
        }
    }

    /**
     * Smoothly zooms the circuit around a specific component-space point
     * (used by native macOS pinch-to-zoom, Windows touchpad/touchscreen pinch,
     * and wheel zoom).
     */
    public void zoomAt(int componentX, int componentY, double factor) {
        double f = Math.max(0.5, Math.min(2.0, factor));
        if (!scalingValid(f)) return;
        Vector pos = getPosVector(componentX, componentY);
        transform.translate(pos.x, pos.y);
        transform.scale(f, f);
        transform.translate(-pos.x, -pos.y);
        isManualScale = true;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
        updateStatusSummary();
        graphicHasChanged();
    }

    private class MouseDispatcher extends MouseAdapter implements MouseMotionListener {
        private Vector pos;
        private boolean isMoved;
        private int statusX;
        private int statusY;
        private javax.swing.Timer longPressTimer;
        private MouseEvent longPressEvent;
        private boolean longPressTriggered;

        private void cancelLongPress() {
            if (longPressTimer != null) {
                longPressTimer.stop();
            }
            longPressEvent = null;
        }

        @Override
        public void mousePressed(MouseEvent e) {
            hadFocusAtClick = hasFocus() || (parent != null && parent.hasMouseFocus());
            pos = new Vector(e.getX(), e.getY());
            isMoved = false;
            longPressTriggered = false;
            cancelLongPress();
            if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()
                    && !GraphicsEnvironment.isHeadless()
                    && activeMouseController == mouseNormal && !isLocked()) {
                longPressEvent = e;
                if (longPressTimer == null) {
                    longPressTimer = new javax.swing.Timer(LONG_PRESS_MENU_MS, ev -> {
                        if (longPressEvent != null && !isMoved && activeMouseController == mouseNormal && !isLocked()) {
                            longPressTriggered = true;
                            MouseEvent trigger = longPressEvent;
                            longPressEvent = null;
                            showContextMenu(trigger);
                        }
                    });
                    longPressTimer.setRepeats(false);
                }
                longPressTimer.restart();
            }
            requestFocusInWindow();
            activeMouseController.pressed(e);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            cancelLongPress();
            if (longPressTriggered) {
                longPressTriggered = false;
                return;
            }
            activeMouseController.released(e);
            if (!(wasMoved(e) || isMoved))
                activeMouseController.clicked(e);
        }

        private boolean wasMoved(MouseEvent e) {
            if (pos == null) // seems to happen in very rare cases
                return false;
            int threshold = de.neemann.digital.gui.modern.ModernUI.isTouchMode()
                    ? Math.max(DRAG_DISTANCE, 12) : DRAG_DISTANCE;
            Vector d = new Vector(e.getX(), e.getY()).sub(pos);
            return Math.abs(d.x) > threshold || Math.abs(d.y) > threshold;
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            if (toolTipHighlighted) {
                removeHighLighted();
                toolTipHighlighted = false;
            }
            lastMousePos = new Vector(e.getX(), e.getY());

            if (getCircuit().getAttributes().get(Keys.IS_GENERIC)) {
                Vector p = getPosVector(e);
                int x = Math.round(p.getXFloat() / SIZE);
                int y = Math.round(p.getYFloat() / SIZE);
                if (x != statusX || y != statusY) {
                    if (getMain() != null)
                        getMain().setStatus("pos: " + x + ", " + y);
                    statusX = x;
                    statusY = y;
                }
            }

            updateHoveredPin(e);
            activeMouseController.moved(e);
        }

        @Override
        public void mouseExited(MouseEvent e) {
            cancelLongPress();
            if (hoveredPin != null || hoveredWirePos != null) {
                hoveredPin = null;
                hoveredPinPos = null;
                hoveredWirePos = null;
                repaint();
            }
        }

        @Override
        public void mouseEntered(MouseEvent e) {
            lastMousePos = new Vector(e.getX(), e.getY());
            activeMouseController.moved(e);
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            lastMousePos = new Vector(e.getX(), e.getY());
            updateHoveredPin(e);
            if (wasMoved(e) || isMoved) {
                cancelLongPress();
                isMoved = true;
                if (!activeMouseController.dragged(e)) {
                    // if active mouse controller does not handle the drag, move the circuit instead.
                    Vector newPos = new Vector(e.getX(), e.getY());
                    Vector delta = newPos.sub(pos);
                    double s = transform.getScaleX();
                    transform.translate(delta.x / s, delta.y / s);
                    isManualScale = true;
                    if (circuitScrollPanel != null)
                        circuitScrollPanel.transformChanged(transform);
                    pos = newPos;
                    graphicHasChanged();
                }
            }
        }
    }

    //MouseController can not be final because its overridden. Maybe checkstyle has a bug?
    //CHECKSTYLE.OFF: FinalClass
    private class MouseController {
        private final Cursor mouseCursor;

        private MouseController(Cursor mouseCursor) {
            this.mouseCursor = mouseCursor;
        }

        void activate() {
            if (activeMouseController != null && activeMouseController != this)
                activeMouseController.deactivate();
            activeMouseController = this;
            shallowCopy = null;
            deleteAction.setEnabled(false);
            copyAction.setEnabled(false);
            cutAction.setEnabled(false);
            rotateAction.setEnabled(false);
            setCursor(mouseCursor);
            graphicHasChanged();
            // mouseNormal keeps the persistent selection visible, so let it
            // re-evaluate the toolbar / delete-action enable state based on
            // whatever the current selection is.
            if (this == mouseNormal)
                updateSelectionActions();
        }

        void deactivate() {
        }

        void clicked(MouseEvent e) {
        }

        void pressed(MouseEvent e) {
        }

        void released(MouseEvent e) {
        }

        void moved(MouseEvent e) {
        }

        /**
         * Is called if the mouse is dragged.
         * If this method returns false, the circuit is moved instead.
         *
         * @param e the mouse event
         * @return false is drag is not handled by controller
         */
        boolean dragged(MouseEvent e) {
            return false;
        }

        public int drawables() {
            return 0;
        }

        public void drawTo(Graphic gr) {
        }

        public void delete() {
        }

        public void rotate() {
        }

        public void escapePressed() {
        }
    }


    private SearchResult getVisualElement(Vector pos, boolean includeText) {
        List<VisualElement> list = getCircuit().getElementListAt(pos, includeText);
        if (list.size() == 1)
            return new SearchResult(SearchResult.State.FOUND, list.get(0));
        else if (list.size() > 1) {
            ItemPicker<VisualElement> picker = new ItemPicker<>(parent, list);
            VisualElement vp = picker.select();
            if (vp == null)
                return new SearchResult(SearchResult.State.CANCELED, null);
            else
                return new SearchResult(SearchResult.State.FOUND, vp);
        }
        return new SearchResult(SearchResult.State.NONE, null);
    }

    //CHECKSTYLE.ON: FinalClass

    private final class MouseControllerNormal extends MouseController {
        private Vector pos;
        private MouseEvent downButton;
        private VisualElement pressedElement;
        private Wire pressedWire;
        private Vector pressedPinPos;
        private Wire pressedWireEndWire;
        private boolean pressedWireEndIsP1;
        private javax.swing.Timer longPressTimer;
        private boolean longPressFired;

        private MouseControllerNormal(Cursor cursor) {
            super(cursor);
        }

        @Override
        void activate() {
            super.activate();
            pos = null;
            pressedElement = null;
            pressedWire = null;
            pressedPinPos = null;
            pressedWireEndWire = null;
            cancelLongPress();
        }

        @Override
        void deactivate() {
            removeHighLighted();
            cancelLongPress();
        }

        /**
         * Stops the long-press timer if it is still running.
         */
        private void cancelLongPress() {
            if (longPressTimer != null) {
                longPressTimer.stop();
                longPressTimer = null;
            }
            longPressFired = false;
        }

        @Override
        void clicked(MouseEvent e) {
            // The dispatcher only calls clicked() when no drag occurred.
            // If the long-press had fired while the button was held the
            // active controller is already mouseMoveElement, which
            // handles its own release/click, so we never get here for
            // that path.
            if (mouse.isSecondaryClick(e)) {
                showContextMenu(e);
                return;
            }

            if (!mouse.isPrimaryClick(e) || !hadFocusAtClick) return;

            Vector p = getPosVector(e);

            Wire clickedWire = getCircuit().getWireAt(p, SIZE2);

            // Magnetic pin click -> start a wire from the snapped pin.
            // If the user clicked directly on a wire segment (e.g. a short wire they want to
            // select/delete), only start wiring when clicking right on top of the pin itself.
            if (!mouse.isClickModifier(e)) {
                Vector pinPos = findNearPinPos(p);
                if (pinPos != null) {
                    boolean onWireBody = clickedWire != null && p.sub(pinPos).len() > SIZE * 0.35;
                    if (!onWireBody) {
                        if (!isLocked()) {
                            clearSelection();
                            mouseWireRect.activate(pinPos);
                        }
                        return;
                    }
                }
            }

            VisualElement element = getCircuit().getElementAt(p, false);

            if (element != null) {
                if (isLocked()) return;
                if (mouse.isClickModifier(e)) {
                    // Ctrl/Shift+click -> toggle the element in the selection.
                    toggleSelection(element);
                } else {
                    // Plain click -> replace the selection with this element,
                    // unless the element is already the sole selected item.
                    if (!selectedElements.contains(element) || selectedElements.size() > 1 || hasWiresSelected()) {
                        setSelection(element);
                    }
                }
                return;
            }

            if (clickedWire != null) {
                if (isLocked()) return;
                if (e.isAltDown()) {
                    clearSelection();
                    mouseWireRect.activate(snapPointOnWire(clickedWire, p));
                    return;
                }
                if (mouse.isClickModifier(e)) {
                    toggleSelection(clickedWire);
                } else if (!selectedWires.contains(clickedWire) || selectedWires.size() > 1 || !selectedElements.isEmpty()) {
                    setSelection(clickedWire);
                }
                return;
            }

            // Click on empty space.
            if (isLocked()) return;
            if (!mouse.isClickModifier(e))
                clearSelection();
        }

        private boolean hasWiresSelected() {
            return !selectedWires.isEmpty();
        }

        @Override
        void pressed(MouseEvent e) {
            downButton = e;
            pos = getPosVector(e);
            pressedElement = getCircuit().getElementAt(pos, false);
            pressedWire = pressedElement == null ? getCircuit().getWireAt(pos, SIZE2) : null;
            pressedWireEndWire = null;
            if (!selectedWires.isEmpty() && mouse.isPrimaryClick(e) && !mouse.isClickModifier(e) && !isLocked()) {
                double handleRadius = de.neemann.digital.gui.modern.ModernUI.isTouchMode() ? SIZE * 0.9 : SIZE * 0.65;
                double bestDist = handleRadius;
                for (Wire w : selectedWires) {
                    double d1 = pos.sub(w.p1).len();
                    if (d1 <= bestDist) {
                        bestDist = d1;
                        pressedWireEndWire = w;
                        pressedWireEndIsP1 = true;
                    }
                    double d2 = pos.sub(w.p2).len();
                    if (d2 <= bestDist) {
                        bestDist = d2;
                        pressedWireEndWire = w;
                        pressedWireEndIsP1 = false;
                    }
                }
            }
            pressedPinPos = (pressedWireEndWire == null && mouse.isPrimaryClick(e) && !mouse.isClickModifier(e) && !isLocked())
                    ? findNearPinPos(pos) : null;
            longPressFired = false;
            cancelLongPress();

            // Double-click on an element body: pick up the element (or the
            // entire multi-selection if it belongs to one) so it follows the
            // mouse without holding the button. The next single click drops it.
            if (e.getClickCount() == 2
                    && mouse.isPrimaryClick(e)
                    && !isLocked()
                    && pressedPinPos == null
                    && pressedElement != null
                    && !pressedElement.isPinPos(raster(pos))) {
                if (selectedElements.contains(pressedElement)
                        && (selectedElements.size() > 1 || !selectedWires.isEmpty())) {
                    startMoveSelectionPickedUp(pos);
                } else {
                    if (!selectedElements.contains(pressedElement))
                        setSelection(pressedElement);
                    mouseMoveElement.activatePickedUp(pressedElement, pos);
                }
                return;
            }

            // Double-click on a wire: pick up the wire (or multi-selection).
            if (e.getClickCount() == 2
                    && mouse.isPrimaryClick(e)
                    && !isLocked()
                    && pressedElement == null
                    && pressedWire != null) {
                if (!selectedWires.contains(pressedWire))
                    setSelection(pressedWire);
                startMoveSelectionPickedUp(pos);
                return;
            }

            // Long press -> drag an unselected element.
            // In touch mode this gesture is left to the context menu: a touch
            // device has no right click, so the long press is the only way to
            // reach the context menu. Picking the element up here would switch
            // the active mouse controller and thereby cancel the menu timer
            // before it fires.
            if (mouse.isPrimaryClick(e) && !isLocked() && pressedPinPos == null
                    && pressedElement != null
                    && !selectedElements.contains(pressedElement)
                    && !de.neemann.digital.gui.modern.ModernUI.isTouchMode()) {
                Vector p0 = pos;
                VisualElement ve = pressedElement;
                if (!ve.isPinPos(raster(p0))) {
                    longPressTimer = new javax.swing.Timer(LONG_PRESS_PICKUP_MS, evt -> {
                        longPressTimer = null;
                        longPressFired = true;
                        if (activeMouseController == MouseControllerNormal.this
                                && !isLocked()
                                && ve == pressedElement) {
                            mouseMoveElement.activate(ve, p0);
                        }
                    });
                    longPressTimer.setRepeats(false);
                    longPressTimer.start();
                }
            }
        }

        @Override
        void released(MouseEvent e) {
            cancelLongPress();
            pressedElement = null;
            pressedWire = null;
            pressedPinPos = null;
            pressedWireEndWire = null;
        }

        @Override
        boolean dragged(MouseEvent e) {
            // A drag started -> the long press loses.
            cancelLongPress();
            if (mouse.isPrimaryClick(downButton)) {
                Vector p = getPosVector(e);
                if (pos == null)
                    pos = p;

                // Drag endpoint handle of a selected wire -> reconnect wire end.
                if (pressedWireEndWire != null && !mouse.isClickModifier(e) && !isLocked()) {
                    Wire orig = pressedWireEndWire;
                    Vector anchor = pressedWireEndIsP1 ? orig.p2 : orig.p1;
                    Vector moving = pressedWireEndIsP1 ? orig.p1 : orig.p2;
                    pressedWireEndWire = null;
                    mouseDragWireEnd.activate(orig, anchor, moving);
                    return activeMouseController.dragged(e);
                }

                // Drag directly from a pin -> drag-to-wire.
                if (pressedPinPos != null && !mouse.isClickModifier(e) && !isLocked()) {
                    Vector startPin = pressedPinPos;
                    pressedPinPos = null;
                    clearSelection();
                    mouseWireRect.activateFromDrag(startPin);
                    return activeMouseController.dragged(e);
                }

                if (pressedElement != null
                        && pressedElement.equalsDescription(DummyElement.RECTDESCRIPTION)) {
                    mouseResizeRect.activate(pressedElement, pos);
                    return activeMouseController.dragged(e);
                }

                // Press on an element body (not a pin): if modifier is held
                // over an unselected element, fall through to box-select;
                // otherwise select (if needed) and immediately start dragging.
                if (pressedElement != null
                        && !pressedElement.isPinPos(raster(pos))
                        && !isLocked()) {
                    if (selectedElements.contains(pressedElement)) {
                        startMoveSelectionFromMouse(pos);
                        return activeMouseController.dragged(e);
                    } else if (!mouse.isClickModifier(e)) {
                        setSelection(pressedElement);
                        startMoveSelectionFromMouse(pos);
                        return activeMouseController.dragged(e);
                    }
                }

                // Press on a wire: drag an already-selected wire to move it,
                // or drag directly from an unselected wire to branch a new wire.
                if (pressedElement == null
                        && pressedWire != null
                        && !mouse.isClickModifier(e)
                        && !isLocked()) {
                    if (selectedWires.contains(pressedWire)) {
                        startMoveSelectionFromMouse(pos);
                        return activeMouseController.dragged(e);
                    }
                    Vector wireStart = snapPointOnWire(pressedWire, pos);
                    clearSelection();
                    mouseWireRect.activateFromDrag(wireStart);
                    return activeMouseController.dragged(e);
                }

                // Empty space drag. Without a modifier -> pan the
                // circuit (return false and let the dispatcher do it).
                // With the click modifier -> classic box select.
                if (!mouse.isClickModifier(e))
                    return false;
                mouseSelect.activate(pos, p);
                return true;
            }
            return !mouse.isSecondaryClick(downButton);
        }

        @Override
        public void rotate() {
            if (isLocked() || !hasSelection()) return;
            if (selectedElements.size() == 1 && selectedWires.isEmpty()) {
                VisualElement ve = selectedElements.iterator().next();
                VisualElement expected = new VisualElement(ve);
                modify(CircuitAutoRouter.createMoveElementWithReroute(
                        ve, ve.getPos(), (ve.getRotate() + 1) & 3,
                        Lang.get("mod_movedOrRotatedElement_N", getToolTipName(ve))));
                reconcileSelection(Collections.singletonList(expected), null);
                graphicHasChanged();
                return;
            }
            Vector[] b = getSelectionBounds();
            if (b[0] == null || b[1] == null) return;
            Vector center = raster(b[0].add(b[1]).div(2));
            ArrayList<Movable> expectedCopies = new ArrayList<>();
            ArrayList<VisualElement> expectedElements = new ArrayList<>();
            ArrayList<Wire> expectedWires = new ArrayList<>();
            for (VisualElement ve : selectedElements) {
                VisualElement copy = new VisualElement(ve);
                expectedCopies.add(copy);
                expectedElements.add(copy);
            }
            for (Wire w : selectedWires) {
                Wire copy = new Wire(w);
                expectedCopies.add(copy);
                expectedWires.add(copy);
            }
            if (!expectedCopies.isEmpty())
                ModifyMoveSelected.rotateElements(expectedCopies, center);
            modify(new ModifyMoveSelection(selectedElements, selectedWires, new Vector(0, 0), 1, center));
            reconcileSelection(expectedElements, expectedWires);
            graphicHasChanged();
        }

        @Override
        public void delete() {
            // Delete the persistent selection (Delete / Backspace key).
            deleteSelection();
        }

        @Override
        public void escapePressed() {
            if (hasSelection()) {
                clearSelection();
            }
        }
    }

    private final class MouseControllerInsertElement extends MouseController {
        private VisualElement element;
        private Vector delta;
        private boolean minRaster;

        private MouseControllerInsertElement(Cursor cursor) {
            super(cursor);
        }

        private void activate(VisualElement element) {
            super.activate();
            this.element = element;
            delta = null;
            deleteAction.setEnabled(true);
            rotateAction.setEnabled(true);
            minRaster = needsMinRaster(element);
        }

        @Override
        void moved(MouseEvent e) {
            updateMousePos(getPosVector(e));
        }

        @Override
        boolean dragged(MouseEvent e) {
            moved(e);
            return true;
        }

        @Override
        void released(MouseEvent e) {
            if (de.neemann.digital.gui.modern.ModernUI.isTouchMode() && mouse.isPrimaryClick(e)) {
                moved(e);
                clicked(e);
            }
        }

        void updateMousePos(Vector pos) {
            if (delta == null) {
                GraphicMinMax minMax = element.getMinMax(false);
                delta = element.getPos().sub(minMax.getMax());
            }
            element.setPos(toMinRaster(pos.add(delta), minRaster));
            repaint();
        }

        @Override
        public void delete() {
            mouseNormal.activate();
        }

        @Override
        public void drawTo(Graphic gr) {
            if (delta != null)
                element.drawTo(gr, Style.HIGHLIGHT);
        }

        @Override
        void clicked(MouseEvent e) {
            if (mouse.isPrimaryClick(e) && !isLocked()) {
                modify(new ModifyInsertElement(element));
                insertWires(element);
            }
            if (!mouse.isClickModifier(e))
                mouseNormal.activate();
        }

        @Override
        public void rotate() {
            element.rotate();
            repaint();
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }

    }

    private boolean needsMinRaster(VisualElement element) {
        if (getCircuit().getAttributes().get(Keys.SHAPE_TYPE) != CustomCircuitShapeType.MINIMIZED)
            return false;

        return element.equalsDescription(In.DESCRIPTION)
                || element.equalsDescription(Out.DESCRIPTION)
                || element.equalsDescription(Clock.DESCRIPTION);
    }

    private void insertWires(VisualElement element) {
        if (tutorialListener == null) {
            Modifications.Builder<Circuit> wires = new Modifications.Builder<>(Lang.get("lib_wires"));
            for (Pin p : element.getPins())
                insertWirePin(p, element, wires);
            modify(wires.build());
        }
    }

    private void insertWirePin(Pin p, VisualElement element, Modifications.Builder<Circuit> wires) {
        TransformRotate tr = new TransformRotate(new Vector(0, 0), element.getRotate());
        Vector pos = new Vector(-SIZE, 0);
        if (p.getDirection() != PinDescription.Direction.input)
            pos = new Vector(SIZE, 0);

        pos = tr.transform(pos);
        pos = pos.add(p.getPos());
        Pin found = null;
        List<VisualElement> el = getCircuit().getElementListAt(pos, false);
        for (VisualElement ve : el) {
            final Pin pinAt = ve.getPinAt(pos);
            if (pinAt != null) {
                if (found != null)
                    return;
                found = pinAt;
            }
            if (ve.isPinPos(p.getPos()))
                return;
        }
        if (found != null && PinDescription.Direction.isInOut(p.getDirection(), found.getDirection())) {
            Wire newWire = new Wire(found.getPos(), p.getPos());
            for (Wire w : getCircuit().getWires())
                if (w.equalsContent(newWire))
                    return;
            wires.add(new ModifyInsertWire(newWire));
        }
    }

    /**
     * Sets the circuit panel used for scrolling
     *
     * @param circuitScrollPanel the panel
     */
    public void setCircuitScrollPanel(CircuitScrollPanel circuitScrollPanel) {
        this.circuitScrollPanel = circuitScrollPanel;
        if (circuitScrollPanel != null)
            circuitScrollPanel.transformChanged(transform);
    }

    private final class MouseControllerMoveElement extends MouseController {
        private VisualElement visualElement;
        private Vector delta;
        private VisualElement originalVisualElement;
        private boolean minRaster;
        /**
         * True while the controller is in "picked up" mode: the element
         * follows the mouse without the user holding any button. A
         * subsequent click (the "drop") places it. Set by
         * {@link #activatePickedUp(VisualElement, Vector)}.
         */
        private boolean pickupMode;
        /**
         * Set by released() on the very first release that follows a
         * pickup activation. The dispatcher will then call clicked()
         * on the same event, which uses this flag to know it should
         * not commit (the element must stay picked up).
         */
        private boolean swallowClick;
        /**
         * Set by dragged() so released() can detect a long-press drag
         * (the dispatcher skips the clicked() call when isMoved is
         * true, so the controller has to commit itself).
         */
        private boolean dragHappened;

        private MouseControllerMoveElement(Cursor cursor) {
            super(cursor);
        }

        private void activate(VisualElement visualElement, Vector pos) {
            super.activate();
            originalVisualElement = visualElement;
            this.visualElement = new VisualElement(visualElement);
            shallowCopy = getCircuit().createShallowCopy();
            shallowCopy.delete(visualElement);
            delta = originalVisualElement.getPos().sub(pos);
            deleteAction.setEnabled(true);
            rotateAction.setEnabled(true);
            copyAction.setEnabled(true);
            minRaster = needsMinRaster(visualElement);
            pickupMode = false;
            swallowClick = false;
            dragHappened = false;
            graphicHasChanged();
        }

        /**
         * Activates the controller in "picked up" mode: the element
         * follows the mouse without requiring a held button, and the
         * next click places it. Used for the double-click gesture.
         */
        private void activatePickedUp(VisualElement visualElement, Vector pos) {
            activate(visualElement, pos);
            pickupMode = true;
            // The very next release/click pair is the second half of
            // the double-click. We have to swallow it via the
            // released/clicked dance because the dispatcher calls
            // both unconditionally.
            swallowClick = true;
        }

        @Override
        void pressed(MouseEvent e) {
            // Drop click: no-op, the actual commit happens on release.
        }

        @Override
        void released(MouseEvent e) {
            if (pickupMode && swallowClick) {
                // Release of the second click of the double-click that
                // picked the element up. Mark the click for swallow;
                // the dispatcher will then call clicked() which sees
                // swallowClick and returns without committing.
                return;
            }
            if (dragHappened) {
                // Long-press drag: the dispatcher won't call clicked()
                // (because wasMoved/isMoved is true), so we trigger
                // it ourselves to commit the move.
                clicked(e);
            }
            // For the no-drag case (pickup-drop, legacy click-pickup)
            // leave the commit to the dispatcher's normal clicked().
        }

        @Override
        void clicked(MouseEvent e) {
            if (swallowClick) {
                // The second click of the pickup double-click. Don't
                // commit; let the user keep moving the mouse without
                // a held button and place the element on the next
                // click.
                swallowClick = false;
                return;
            }
            if (!isLocked()) {
                visualElement.setPos(visualElement.getPos());
                if (!visualElement.getPos().equals(originalVisualElement.getPos())
                        || visualElement.getRotate() != originalVisualElement.getRotate()) {
                    modify(CircuitAutoRouter.createMoveElementWithReroute(
                            originalVisualElement, visualElement.getPos(), visualElement.getRotate(),
                            Lang.get("mod_movedOrRotatedElement_N", getToolTipName(originalVisualElement))));
                    insertWires(visualElement);
                }
            }
            // After any move (long-press or double-click pickup drop),
            // re-bind selection to the live element in getCircuit() (since
            // UndoManager deep-copies the circuit on the first modification).
            reconcileSelection(Collections.singletonList(visualElement), null);
            pickupMode = false;
            swallowClick = false;
            mouseNormal.activate();
        }

        @Override
        void moved(MouseEvent e) {
            if (!isLocked()) {
                Vector pos = getPosVector(e);
                visualElement.setPos(toMinRaster(pos.add(delta), minRaster));
                repaint();
            }
        }

        @Override
        boolean dragged(MouseEvent e) {
            // Long-press -> drag: the user is still holding the mouse
            // button, so the dispatcher routes mouseDragged events to
            // us. We move the element exactly like in the moved() path
            // (which is used by the pickup and legacy click-to-pick-up
            // flows).
            if (!isLocked()) {
                Vector pos = getPosVector(e);
                visualElement.setPos(toMinRaster(pos.add(delta), minRaster));
                repaint();
                dragHappened = true;
                return true;
            }
            return false;
        }

        @Override
        public void drawTo(Graphic gr) {
            visualElement.drawTo(gr, Style.HIGHLIGHT);
        }

        @Override
        public void delete() {
            if (!isLocked()) {
                isManualScale = true;
                selectedElements.remove(originalVisualElement);
                modify(new ModifyDeleteElement(originalVisualElement));
                mouseNormal.activate();
            }
        }

        @Override
        public void rotate() {
            if (!isLocked()) {
                visualElement.rotate();
                repaint();
            }
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }
    }

    private final class MouseControllerMoveWire extends MouseController {
        private Wire wire;
        private List<Wire> routedPreview = new ArrayList<>();
        private Vector pos;
        private Wire originalWire;

        private MouseControllerMoveWire(Cursor cursor) {
            super(cursor);
        }

        private void activate(Wire wire, Vector pos) {
            super.activate();
            originalWire = wire;
            shallowCopy = getCircuit().createShallowCopy();
            shallowCopy.delete(originalWire);
            this.wire = new Wire(wire);
            this.routedPreview = Collections.singletonList(this.wire);
            this.pos = raster(pos);
            deleteAction.setEnabled(true);
            removeHighLighted();
            graphicHasChanged();
        }

        private void updateRoutedPreview() {
            Circuit obstacleCircuit = shallowCopy != null ? shallowCopy : getCircuit();
            if (CircuitAutoRouter.intersectsElementBody(obstacleCircuit, wire)) {
                Vector safeP1 = CircuitAutoRouter.pushOutsideElements(obstacleCircuit, wire.p1);
                Vector safeP2 = CircuitAutoRouter.pushOutsideElements(obstacleCircuit, wire.p2);
                boolean preferH = Math.abs(safeP2.x - safeP1.x) >= Math.abs(safeP2.y - safeP1.y);
                routedPreview = CircuitAutoRouter.route(obstacleCircuit, safeP1, safeP2, preferH, null);
            } else {
                routedPreview = Collections.singletonList(wire);
            }
        }

        @Override
        void clicked(MouseEvent e) {
            if (!originalWire.p1.equals(wire.p1)) {
                removeHighLighted();
                if (routedPreview.size() == 1 && routedPreview.get(0) == wire) {
                    modify(new ModifyMoveWire(originalWire, wire));
                } else {
                    Modifications.Builder<Circuit> mb = new Modifications.Builder<>(Lang.get("mod_movedWire"));
                    mb.add(new ModifyDeleteWire(originalWire));
                    for (Wire seg : routedPreview) {
                        mb.add(new ModifyInsertWire(seg).checkIfLenZero());
                    }
                    modify(mb.build());
                }
                getCircuit().elementsMoved();
            }
            mouseNormal.activate();
        }

        @Override
        void moved(MouseEvent e) {
            Vector nextPos = raster(getPosVector(e));
            final Vector delta = nextPos.sub(this.pos);
            if (!delta.isZero()) {
                wire.move(delta);
                wire.noDot();
                updateRoutedPreview();
                isManualScale = true;
                repaint();
            }
            this.pos = nextPos;
        }

        @Override
        public void delete() {
            isManualScale = true;
            selectedWires.remove(originalWire);
            modify(new ModifyDeleteWire(originalWire));
            mouseNormal.activate();
        }

        @Override
        public void drawTo(Graphic gr) {
            for (Wire seg : routedPreview) {
                seg.drawTo(gr, Style.HIGHLIGHT);
            }
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }
    }

    private void deleteDuringWiring(Vector startPos) {
        if (!isLocked()) {
            Circuit c = getCircuit();
            Wire target = null;
            if (lastMousePos != null) {
                Vector cursorWorld = getPosVector(lastMousePos.x, lastMousePos.y);
                target = c.getWireAt(cursorWorld, SIZE2);
            }
            if (target == null && startPos != null) {
                target = c.getWireAt(startPos, SIZE2);
            }
            if (target != null) {
                selectedWires.remove(target);
                modify(new ModifyDeleteWire(target));
                getCircuit().elementsMoved();
            }
        }
        mouseNormal.activate();
    }

    private final class MouseControllerWireDiag extends MouseController {
        private Wire wire;
        private boolean dragInitiated;

        private MouseControllerWireDiag(Cursor cursor) {
            super(cursor);
        }

        private void activate(Vector startPos, Vector endPos, boolean fromDrag) {
            super.activate();
            deleteAction.setEnabled(!isLocked());
            dragInitiated = fromDrag;
            wire = new Wire(raster(startPos), raster(endPos));
            setWiringStatus(
                    "连线中（斜线） · D 切换直角 · Del 删除/取消 · 右键/Esc 取消",
                    "Wiring (diagonal) · D orthogonal · Del delete/cancel · Right-click/Esc cancel");
        }

        @Override
        public void delete() {
            deleteDuringWiring(wire != null ? wire.p1 : null);
        }

        @Override
        void moved(MouseEvent e) {
            wire.setP2(snapWirePos(getPosVector(e)));
            repaint();
        }

        @Override
        boolean dragged(MouseEvent e) {
            moved(e);
            return true;
        }

        @Override
        void released(MouseEvent e) {
            if ((dragInitiated || de.neemann.digital.gui.modern.ModernUI.isTouchMode())
                    && mouse.isPrimaryClick(e) && wire != null) {
                wire.setP2(snapWirePos(getPosVector(e)));
                if (!wire.p1.equals(wire.p2)) {
                    clicked(e);
                } else {
                    dragInitiated = false;
                }
            }
        }

        @Override
        void clicked(MouseEvent e) {
            dragInitiated = false;
            if (mouse.isClickModifier(e)) {
                Vector pos = raster(getPosVector(e));
                Wire wire = getCircuit().getWireAt(pos, SIZE2);
                if (wire != null)
                    mouseMoveWire.activate(wire, pos);
            } else {
                if (mouse.isSecondaryClick(e))
                    mouseNormal.activate();
                else if (mouse.isPrimaryClick(e)) {
                    boolean clickOnWire = getCircuit().isWireAt(wire.p2);
                    modify(new ModifyInsertWire(wire).checkIfLenZero());
                    if (clickOnWire || getCircuit().isPinPos(wire.p2))
                        mouseNormal.activate();
                    else
                        mouseWireRect.activate(wire.p2);
                }
            }
        }

        @Override
        public void drawTo(Graphic gr) {
            wire.drawTo(gr, Style.HIGHLIGHT);
        }

        @Override
        public void escapePressed() {
            dragInitiated = false;
            mouseNormal.activate();
        }

        private void rectangularWire() {
            boolean wasDrag = dragInitiated;
            mouseWireRect.activate(wire.p1, wire.p2, wasDrag);
        }
    }

    private final class MouseControllerWireRect extends MouseController {
        private List<Wire> previewWires = new ArrayList<>();
        private boolean selectionMade;
        private boolean firstHorizontal;
        private boolean dragInitiated;
        private Vector initialPos;
        private Vector lastPosition;

        private MouseControllerWireRect(Cursor cursor) {
            super(cursor);
        }

        private void activate(Vector startPos) {
            startPos = raster(startPos);
            activate(startPos, startPos, false);
            selectionMade = false;
        }

        private void activateFromDrag(Vector startPos) {
            startPos = raster(startPos);
            activate(startPos, startPos, true);
            selectionMade = false;
        }

        private void activate(Vector startPos, Vector endPos, boolean fromDrag) {
            super.activate();
            deleteAction.setEnabled(!isLocked());
            dragInitiated = fromDrag;
            initialPos = raster(startPos);
            selectionMade = true;
            lastPosition = raster(endPos);
            setWiringStatus(
                    "连线中（自动避障） · F/空格 切换拐角 · D 切换斜线 · Del 删除/取消 · 右键/Esc 取消",
                    "Wiring (auto-avoid) · F/Space flip corner · D diagonal · Del delete/cancel · Right-click/Esc cancel");
            setWires();
        }

        @Override
        public void delete() {
            deleteDuringWiring(initialPos);
        }

        @Override
        void moved(MouseEvent e) {
            lastPosition = snapWirePos(getPosVector(e));
            Vector delta = lastPosition.sub(initialPos);
            if (delta.isZero()) {
                selectionMade = false;
            } else if (!selectionMade) {
                int adx = Math.abs(delta.x);
                int ady = Math.abs(delta.y);
                if (adx >= SIZE || ady >= SIZE) {
                    firstHorizontal = adx >= ady;
                    selectionMade = true;
                }
            }
            setWires();
        }

        @Override
        boolean dragged(MouseEvent e) {
            moved(e);
            return true;
        }

        @Override
        void released(MouseEvent e) {
            if ((dragInitiated || de.neemann.digital.gui.modern.ModernUI.isTouchMode())
                    && mouse.isPrimaryClick(e) && initialPos != null) {
                lastPosition = snapWirePos(getPosVector(e));
                setWires();
                if (!initialPos.equals(lastPosition)) {
                    clicked(e);
                } else {
                    dragInitiated = false;
                }
            }
        }

        private void setWires() {
            if (initialPos == null || lastPosition == null || initialPos.equals(lastPosition)) {
                previewWires = Collections.emptyList();
            } else {
                previewWires = CircuitAutoRouter.route(getCircuit(), initialPos, lastPosition, firstHorizontal, null);
            }
            repaint();
        }

        @Override
        void clicked(MouseEvent e) {
            dragInitiated = false;
            if (mouse.isClickModifier(e)) {
                Vector pos = raster(getPosVector(e));
                Wire wire = getCircuit().getWireAt(pos, SIZE2);
                if (wire != null)
                    mouseMoveWire.activate(wire, pos);
            } else {
                if (mouse.isSecondaryClick(e))
                    mouseNormal.activate();
                else if (mouse.isPrimaryClick(e)) {
                    boolean clickOnWire = getCircuit().isWireAt(lastPosition);
                    if (!previewWires.isEmpty()) {
                        Modifications.Builder<Circuit> mb = new Modifications.Builder<>(Lang.get("mod_insertWire"));
                        for (Wire seg : previewWires) {
                            mb.add(new ModifyInsertWire(seg).checkIfLenZero());
                        }
                        modify(mb.build());
                    }
                    if (clickOnWire || getCircuit().isPinPos(lastPosition))
                        mouseNormal.activate();
                    else {
                        initialPos = lastPosition;
                        selectionMade = false;
                        previewWires = Collections.emptyList();
                    }
                }
            }
        }

        @Override
        public void drawTo(Graphic gr) {
            for (Wire seg : previewWires) {
                seg.drawTo(gr, Style.HIGHLIGHT);
            }
        }

        @Override
        public void escapePressed() {
            dragInitiated = false;
            mouseNormal.activate();
        }

        void diagonalWire() {
            boolean wasDrag = dragInitiated;
            mouseWireDiag.activate(initialPos, lastPosition, wasDrag);
            repaint();
        }

        private void flipWire() {
            selectionMade = true;
            firstHorizontal = !firstHorizontal;
            setWires();
        }
    }

    private final class MouseControllerDragWireEnd extends MouseController {
        private Wire origWire;
        private Vector anchorPos;
        private Vector movingPos;
        private boolean firstHorizontal;
        private boolean selectionMade;
        private List<Wire> previewWires = new ArrayList<>();

        private MouseControllerDragWireEnd(Cursor cursor) {
            super(cursor);
        }

        private void activate(Wire wire, Vector anchor, Vector moving) {
            super.activate();
            deleteAction.setEnabled(!isLocked());
            this.origWire = wire;
            this.anchorPos = raster(anchor);
            this.movingPos = raster(moving);
            this.selectionMade = false;
            this.firstHorizontal = Math.abs(movingPos.x - anchorPos.x) >= Math.abs(movingPos.y - anchorPos.y);
            shallowCopy = getCircuit().createShallowCopy();
            shallowCopy.delete(origWire);
            setWiringStatus(
                    "拖动导线末端重连 · 吸附至新引脚或导线 · F/空格 切换拐角 · Del 删除 · Esc 取消",
                    "Reconnect wire end · Snap to pin or wire · F/Space flip corner · Del delete · Esc cancel");
            reroutePreview();
        }

        @Override
        public void delete() {
            if (!isLocked() && origWire != null) {
                selectedWires.remove(origWire);
                modify(new ModifyDeleteWire(origWire));
                getCircuit().elementsMoved();
            }
            clearSelection();
            mouseNormal.activate();
        }

        private void reroutePreview() {
            if (anchorPos == null || movingPos == null || anchorPos.equals(movingPos)) {
                previewWires = Collections.emptyList();
            } else {
                Circuit obstacleCircuit = shallowCopy != null ? shallowCopy : getCircuit();
                previewWires = CircuitAutoRouter.route(obstacleCircuit, anchorPos, movingPos, firstHorizontal, null);
            }
            repaint();
        }

        private void updateTarget(MouseEvent e) {
            movingPos = snapWirePos(getPosVector(e));
            Vector delta = movingPos.sub(anchorPos);
            if (delta.isZero()) {
                selectionMade = false;
            } else if (!selectionMade) {
                int adx = Math.abs(delta.x);
                int ady = Math.abs(delta.y);
                if (adx >= SIZE || ady >= SIZE) {
                    firstHorizontal = adx >= ady;
                    selectionMade = true;
                }
            }
            reroutePreview();
        }

        @Override
        void moved(MouseEvent e) {
            updateTarget(e);
        }

        @Override
        boolean dragged(MouseEvent e) {
            updateTarget(e);
            return true;
        }

        @Override
        void released(MouseEvent e) {
            updateTarget(e);
            commit();
        }

        @Override
        void clicked(MouseEvent e) {
            if (mouse.isSecondaryClick(e)) {
                escapePressed();
            } else if (mouse.isPrimaryClick(e)) {
                commit();
            }
        }

        private void commit() {
            if (!isLocked() && origWire != null) {
                Modifications.Builder<Circuit> mb = new Modifications.Builder<>(
                        de.neemann.digital.gui.modern.ModernUI.words("重连导线末端", "Reconnect Wire End"));
                mb.add(new ModifyDeleteWire(origWire));
                for (Wire seg : previewWires) {
                    mb.add(new ModifyInsertWire(seg).checkIfLenZero());
                }
                modify(mb.build());
                getCircuit().elementsMoved();
            }
            clearSelection();
            mouseNormal.activate();
        }

        private void flipWire() {
            selectionMade = true;
            firstHorizontal = !firstHorizontal;
            reroutePreview();
        }

        @Override
        public void drawTo(Graphic gr) {
            for (Wire seg : previewWires) {
                seg.drawTo(gr, Style.HIGHLIGHT);
            }
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }
    }

    private final class MouseControllerWireSplit extends MouseController {
        private List<Wire> previewWires = new ArrayList<>();
        private Wire origWire;

        private MouseControllerWireSplit(Cursor cursor) {
            super(cursor);
        }

        private void activate(Wire w, Vector startPos) {
            super.activate();
            origWire = w;
            shallowCopy = getCircuit().createShallowCopy();
            shallowCopy.delete(w);
            updateSplitPoint(startPos);
            setWiringStatus(
                    "分割导线（自动避障） · 单击确认 · 右键/Esc 取消",
                    "Split wire (auto-avoid) · Click to confirm · Right-click/Esc cancel");
        }

        private void updateSplitPoint(Vector rawPos) {
            Circuit obstacleCircuit = shallowCopy != null ? shallowCopy : getCircuit();
            Vector p = CircuitAutoRouter.pushOutsideElements(obstacleCircuit, rawPos);
            List<Wire> segs = new ArrayList<>();
            boolean h1 = Math.abs(p.x - origWire.p1.x) >= Math.abs(p.y - origWire.p1.y);
            boolean h2 = Math.abs(origWire.p2.x - p.x) >= Math.abs(origWire.p2.y - p.y);
            segs.addAll(CircuitAutoRouter.route(obstacleCircuit, origWire.p1, p, h1, null));
            segs.addAll(CircuitAutoRouter.route(obstacleCircuit, p, origWire.p2, h2, null));
            previewWires = segs;
            repaint();
        }

        @Override
        void moved(MouseEvent e) {
            updateSplitPoint(getPosVector(e));
        }

        @Override
        void clicked(MouseEvent e) {
            if (mouse.isPrimaryClick(e)) {
                Modifications.Builder<Circuit> m = new Modifications.Builder<>(Lang.get("mod_splitWire"));
                m.add(new ModifyDeleteWire(origWire));
                for (Wire seg : previewWires) {
                    m.add(new ModifyInsertWire(seg).checkIfLenZero());
                }
                modify(m.build());
                getCircuit().elementsMoved();
                mouseNormal.activate();
            } else if (mouse.isSecondaryClick(e))
                escapePressed();
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }

        @Override
        public void drawTo(Graphic gr) {
            for (Wire seg : previewWires) {
                seg.drawTo(gr, Style.HIGHLIGHT);
            }
        }
    }

    private final class MouseControllerSelect extends MouseController {
        private static final int MIN_SIZE = 8;
        private Vector corner1;
        private Vector corner2;
        private boolean wasReleased;
        private boolean moveOnDragging;

        private MouseControllerSelect(Cursor cursor) {
            super(cursor);
        }

        private void activate(Vector corner1, Vector corner2) {
            super.activate();
            this.corner1 = corner1;
            this.corner2 = corner2;
            deleteAction.setEnabled(true);
            copyAction.setEnabled(true);
            cutAction.setEnabled(true);
            rotateAction.setEnabled(true);
            wasReleased = false;
            updateHighlighting();
        }

        @Override
        void clicked(MouseEvent e) {
            if (mouse.isPrimaryClick(e)) {
                mouseNormal.activate();
                removeHighLighted();
            } else if (mouse.isSecondaryClick(e)) {
                editGroup(Vector.min(corner1, corner2), Vector.max(corner1, corner2));
                mouseNormal.activate();
                removeHighLighted();
            }
        }

        @Override
        void released(MouseEvent e) {
            wasReleased = true;
            Vector dif = corner1.sub(corner2);
            if (Math.abs(dif.x) > MIN_SIZE && Math.abs(dif.y) > MIN_SIZE) {
                // Commit the box selection to the persistent selection set
                // so the user can immediately Delete / long-press-move / etc.
                setSelectionFromRect(Vector.min(corner1, corner2),
                        Vector.max(corner1, corner2));
                mouseNormal.activate();
            } else {
                removeHighLighted();
                mouseNormal.activate();
            }
        }

        @Override
        void pressed(MouseEvent e) {
            moveOnDragging = mouse.isPrimaryClick(e);
        }

        @Override
        boolean dragged(MouseEvent e) {
            if (wasReleased) {
                if (moveOnDragging) {
                    if (!isLocked())
                        mouseMoveSelected.activate(corner1, corner2, getPosVector(e));
                } else
                    return false;
            } else {
                corner2 = getPosVector(e);
                updateHighlighting();
            }
            return true;
        }

        private void updateHighlighting() {
            ArrayList<Drawable> elements = getCircuit().getElementsToHighlight(Vector.min(corner1, corner2), Vector.max(corner1, corner2));
            removeHighLighted();
            if (elements != null)
                addHighLighted(elements);

            repaint();
        }

        public void release() {
            this.wasReleased = true;
        }

        @Override
        public void drawTo(Graphic gr) {
            Vector p1 = new Vector(corner1.x, corner2.y);
            Vector p2 = new Vector(corner2.x, corner1.y);
            gr.drawLine(corner1, p1, Style.DASH);
            gr.drawLine(p1, corner2, Style.DASH);
            gr.drawLine(p2, corner2, Style.DASH);
            gr.drawLine(corner1, p2, Style.DASH);
        }

        @Override
        public void delete() {
            if (!isLocked()) {
                isManualScale = true;
                modify(new ModifyDeleteRect(Vector.min(corner1, corner2), Vector.max(corner1, corner2)));
                mouseNormal.activate();
            }
        }

        public void rotate() {
            if (!isLocked()) {
                mouseMoveSelected.activate(corner1, corner2, lastMousePos);
                mouseMoveSelected.rotate();
            }
        }

        @Override
        public void escapePressed() {
            removeHighLighted();
            mouseNormal.activate();
        }
    }

    private final class MouseControllerMoveSelected extends MouseController {
        private ArrayList<Drawable> drawables;
        private ArrayList<Movable> movables;
        private ArrayList<VisualElement> previewElements;
        private ArrayList<Wire> previewWires;
        private ArrayList<VisualElement> originElements;
        private ArrayList<Wire> originWires;
        private boolean selectionMode;
        private boolean pickupMode;
        private boolean swallowClick;
        private Vector lastPos;
        private Vector center;
        private Vector accumulatedDelta;
        private int accumulatedRotate;
        private Vector min;
        private Vector max;

        private MouseControllerMoveSelected(Cursor cursor) {
            super(cursor);
        }

        private void activate(Vector corner1, Vector corner2, Vector pos) {
            super.activate();
            rotateAction.setEnabled(true);
            selectionMode = false;
            pickupMode = false;
            swallowClick = false;
            originElements = null;
            originWires = null;
            previewWires = null;
            lastPos = pos;
            center = raster(corner1.add(corner2).div(2));

            accumulatedDelta = new Vector(0, 0);
            accumulatedRotate = 0;
            min = Vector.min(corner1, corner2);
            max = Vector.max(corner1, corner2);
            Circuit.RectContainer rectElements = getCircuit().copyElementsInRect(min, max, library.getShapeFactory());
            if (rectElements == null) {
                drawables = null;
                movables = null;
                mouseNormal.activate();
            } else {
                drawables = rectElements.getDrawables();
                movables = rectElements.getMovables();
                shallowCopy = getCircuit().createShallowCopy();
                shallowCopy.delete(min, max);
            }
            removeHighLighted();
        }

        private void activateSelection(Collection<VisualElement> selElements, Collection<Wire> selWires, Vector pos) {
            super.activate();
            rotateAction.setEnabled(true);
            selectionMode = true;
            pickupMode = false;
            swallowClick = false;
            lastPos = pos;
            accumulatedDelta = new Vector(0, 0);
            accumulatedRotate = 0;
            originElements = new ArrayList<>(selElements);
            originWires = new ArrayList<>(selWires);

            Vector[] b = computeBounds(originElements, originWires);
            if (b[0] == null || b[1] == null) {
                drawables = null;
                movables = null;
                mouseNormal.activate();
                return;
            }
            min = b[0];
            max = b[1];
            center = raster(min.add(max).div(2));

            drawables = new ArrayList<>();
            movables = new ArrayList<>();
            previewElements = new ArrayList<>();
            previewWires = new ArrayList<>();
            shallowCopy = getCircuit().createShallowCopy();
            ShapeFactory sf = library.getShapeFactory();
            for (VisualElement ve : originElements) {
                VisualElement copy = new VisualElement(ve).setShapeFactory(sf);
                drawables.add(copy);
                movables.add(copy);
                previewElements.add(copy);
                shallowCopy.delete(ve);
            }
            for (Wire w : originWires) {
                Wire copy = new Wire(w);
                drawables.add(copy);
                movables.add(copy);
                previewWires.add(copy);
                shallowCopy.delete(w);
            }
            if (movables.isEmpty()) {
                mouseNormal.activate();
                return;
            }
            removeHighLighted();
            graphicHasChanged();
        }

        private void activateSelectionPickedUp(Collection<VisualElement> selElements, Collection<Wire> selWires, Vector pos) {
            activateSelection(selElements, selWires, pos);
            if (activeMouseController == this) {
                pickupMode = true;
                swallowClick = true;
            }
        }

        private void moveTo(Vector pos) {
            if (movables == null || lastPos == null) return;
            Vector delta = raster(pos.sub(lastPos));
            if (delta.x != 0 || delta.y != 0) {
                for (Movable m : movables)
                    m.move(delta);
                accumulatedDelta = accumulatedDelta.add(delta);
                repaint();
                lastPos = lastPos.add(delta);
                center = center.add(delta);
            }
        }

        private void commitAndDeactivate() {
            if (accumulatedDelta.x != 0 || accumulatedDelta.y != 0 || accumulatedRotate != 0) {
                if (selectionMode) {
                    modify(new ModifyMoveSelection(originElements, originWires, accumulatedDelta, accumulatedRotate, center));
                    reconcileSelection(previewElements, previewWires);
                } else {
                    modify(new ModifyMoveSelected(min, max, accumulatedDelta, accumulatedRotate, center));
                    getCircuit().elementsMoved();
                }
            }
            pickupMode = false;
            swallowClick = false;
            mouseNormal.activate();
        }

        @Override
        void moved(MouseEvent e) {
            if (pickupMode)
                moveTo(getPosVector(e));
            else
                lastPos = getPosVector(e);
        }

        @Override
        boolean dragged(MouseEvent e) {
            moveTo(getPosVector(e));
            return true;
        }

        @Override
        void released(MouseEvent e) {
            if (pickupMode) {
                // In pickup mode, release of the initial double-click is swallowed
                // in clicked(); release of the drop click commits in clicked().
                return;
            }
            commitAndDeactivate();
        }

        @Override
        void clicked(MouseEvent e) {
            if (pickupMode) {
                if (swallowClick) {
                    swallowClick = false;
                    return;
                }
                commitAndDeactivate();
            }
        }

        @Override
        public void escapePressed() {
            pickupMode = false;
            swallowClick = false;
            mouseNormal.activate();
        }

        @Override
        public void rotate() {
            if (movables == null) return;
            ModifyMoveSelected.rotateElements(movables, center);
            repaint();
            accumulatedRotate++;
        }

        @Override
        public int drawables() {
            return drawables == null ? 0 : drawables.size();
        }

        @Override
        public void drawTo(Graphic gr) {
            if (drawables != null)
                for (Drawable m : drawables)
                    m.drawTo(gr, Style.HIGHLIGHT);
        }
    }

    /**
     * Undoable modification that moves and/or rotates an exact set of selected
     * elements and wires (rather than everything inside a bounding rectangle).
     */
    private static final class ModifyMoveSelection implements Modification<Circuit> {
        private final ArrayList<ElementRef> elementRefs;
        private final ArrayList<WireRef> wireRefs;
        private final Vector accumulatedDelta;
        private final int accumulatedRotate;
        private final Vector center;

        private static final class ElementRef {
            private final String name;
            private final Vector pos;

            private ElementRef(VisualElement ve) {
                this.name = ve.getElementName();
                this.pos = new Vector(ve.getPos());
            }
        }

        private static final class WireRef {
            private final Vector p1;
            private final Vector p2;

            private WireRef(Wire w) {
                this.p1 = new Vector(w.p1);
                this.p2 = new Vector(w.p2);
            }
        }

        private ModifyMoveSelection(Collection<VisualElement> elements, Collection<Wire> wires,
                                    Vector accumulatedDelta, int accumulatedRotate, Vector center) {
            this.elementRefs = new ArrayList<>();
            for (VisualElement ve : elements)
                this.elementRefs.add(new ElementRef(ve));
            this.wireRefs = new ArrayList<>();
            for (Wire w : wires)
                this.wireRefs.add(new WireRef(w));
            this.accumulatedDelta = new Vector(accumulatedDelta);
            this.accumulatedRotate = accumulatedRotate;
            this.center = new Vector(center);
        }

        @Override
        public void modify(Circuit circuit) {
            ArrayList<Movable> list = new ArrayList<>();
            ArrayList<VisualElement> circuitElements = circuit.getElements();
            boolean[] usedEl = new boolean[circuitElements.size()];
            Set<Integer> movedElIndices = new HashSet<>();
            for (ElementRef ref : elementRefs) {
                for (int i = 0; i < circuitElements.size(); i++) {
                    if (!usedEl[i]) {
                        VisualElement ve = circuitElements.get(i);
                        if (ve.getPos().equals(ref.pos) && ve.getElementName().equals(ref.name)) {
                            usedEl[i] = true;
                            movedElIndices.add(i);
                            list.add(ve);
                            break;
                        }
                    }
                }
            }
            ArrayList<Wire> circuitWires = circuit.getWires();
            boolean[] usedWires = new boolean[circuitWires.size()];
            Set<Wire> movedWireSet = new HashSet<>();
            for (WireRef ref : wireRefs) {
                for (int i = 0; i < circuitWires.size(); i++) {
                    if (!usedWires[i]) {
                        Wire w = circuitWires.get(i);
                        if ((w.p1.equals(ref.p1) && w.p2.equals(ref.p2))
                                || (w.p1.equals(ref.p2) && w.p2.equals(ref.p1))) {
                            usedWires[i] = true;
                            movedWireSet.add(w);
                            list.add(w);
                            break;
                        }
                    }
                }
            }
            if (list.isEmpty()) {
                return;
            }

            // Preserve logical connections of any moved element whose net is not rigidly moved
            List<CircuitAutoRouter.LogicalNet> affectedNets = new ArrayList<>();
            if (!movedElIndices.isEmpty()) {
                List<CircuitAutoRouter.LogicalNet> allNets = CircuitAutoRouter.extractNets(circuit);
                Set<Wire> wiresToRemove = new HashSet<>();
                for (CircuitAutoRouter.LogicalNet net : allNets) {
                    if (net.getWires().isEmpty() && net.getPins().size() < 2) {
                        continue;
                    }
                    boolean touchesMoved = false;
                    boolean allInternal = true;
                    for (CircuitAutoRouter.PinRef pr : net.getPins()) {
                        if (movedElIndices.contains(pr.getElementIndex())) {
                            touchesMoved = true;
                        } else {
                            allInternal = false;
                        }
                    }
                    boolean allWiresMoved = movedWireSet.containsAll(net.getWires());
                    if (touchesMoved && !(allInternal && allWiresMoved)) {
                        affectedNets.add(net);
                        wiresToRemove.addAll(net.getWires());
                    }
                }
                list.removeAll(wiresToRemove);
                circuit.getWires().removeAll(wiresToRemove);
            }

            for (Movable m : list)
                m.move(accumulatedDelta);
            for (int i = 0; i < accumulatedRotate; i++)
                ModifyMoveSelected.rotateElements(list, center);

            // Ensure manually dragged/moved wires never remain cutting through element bodies
            ArrayList<Wire> reroutedMovedWires = new ArrayList<>();
            ArrayList<Wire> movedWiresToReplace = new ArrayList<>();
            for (Movable m : list) {
                if (m instanceof Wire w && CircuitAutoRouter.intersectsElementBody(circuit, w)) {
                    movedWiresToReplace.add(w);
                    Vector safeP1 = CircuitAutoRouter.pushOutsideElements(circuit, w.p1);
                    Vector safeP2 = CircuitAutoRouter.pushOutsideElements(circuit, w.p2);
                    boolean preferH = Math.abs(safeP2.x - safeP1.x) >= Math.abs(safeP2.y - safeP1.y);
                    reroutedMovedWires.addAll(CircuitAutoRouter.route(circuit, safeP1, safeP2, preferH, null));
                }
            }
            if (!movedWiresToReplace.isEmpty()) {
                circuit.getWires().removeAll(movedWiresToReplace);
            }
            if (!reroutedMovedWires.isEmpty()) {
                circuit.add(reroutedMovedWires);
            }

            if (!affectedNets.isEmpty()) {
                CircuitAutoRouter.NetOccupancy occupancy = new CircuitAutoRouter.NetOccupancy();
                occupancy.addWires(circuit.getWires());
                ArrayList<Wire> newWires = new ArrayList<>();
                for (CircuitAutoRouter.LogicalNet net : affectedNets) {
                    List<Vector> pts = net.getPins().size() >= 2
                            ? CircuitAutoRouter.collectNetPinPoints(circuitElements, net)
                            : CircuitAutoRouter.collectNetPoints(circuitElements, net);
                    newWires.addAll(CircuitAutoRouter.routeNetIsolated(circuit, pts, occupancy));
                }
                if (!newWires.isEmpty()) {
                    circuit.add(newWires);
                }
            }
            circuit.elementsMoved();
        }

        @Override
        public String toString() {
            return Lang.get("mod_movedSelected");
        }
    }

    private final class MouseControllerInsertCopied extends MouseController {
        private ArrayList<Movable> elements;
        private Vector lastPos;

        private MouseControllerInsertCopied(Cursor cursor) {
            super(cursor);
        }

        private void activate(ArrayList<Movable> elements, Vector pos) {
            super.activate();
            this.elements = elements;
            lastPos = pos;

            Vector max = null;
            for (Movable m : elements)
                if (m instanceof VisualElement) {
                    GraphicMinMax mm = ((VisualElement) m).getMinMax(false);
                    if (max == null)
                        max = mm.getMax();
                    else
                        max = Vector.max(max, mm.getMax());
                } else if (m instanceof Wire) {
                    Wire w = (Wire) m;
                    if (max == null)
                        max = Vector.max(w.p1, w.p2);
                    else
                        max = Vector.max(max, w.p1, w.p2);
                }

            if (max != null) {
                Vector delta = CircuitComponent.raster(lastPos.sub(max));
                for (Movable m : elements)
                    m.move(delta);
            }

            deleteAction.setEnabled(true);
            rotateAction.setEnabled(true);
        }

        @Override
        void moved(MouseEvent e) {
            if (elements != null) {
                Vector pos = getPosVector(e);
                Vector delta = raster(pos.sub(lastPos));

                if (delta.x != 0 || delta.y != 0) {
                    for (Movable m : elements)
                        m.move(delta);

                    repaint();
                    lastPos = lastPos.add(delta);
                }
            }
        }

        @Override
        public int drawables() {
            if (elements == null)
                return 0;
            return elements.size();
        }

        @Override
        public void drawTo(Graphic gr) {
            if (elements != null)
                for (Movable m : elements)
                    if (m instanceof Drawable)
                        ((Drawable) m).drawTo(gr, Style.HIGHLIGHT);
        }

        @Override
        public void delete() {
            mouseNormal.activate();
        }

        @Override
        void clicked(MouseEvent e) {
            if (elements != null && mouse.isPrimaryClick(e)) {
                Modifications.Builder<Circuit> builder = new Modifications.Builder<>(Lang.get("mod_insertCopied"));
                ArrayList<Wire> wires = new ArrayList<>();
                for (Movable m : elements) {
                    if (m instanceof Wire)
                        wires.add((Wire) m);
                    if (m instanceof VisualElement)
                        builder.add(new ModifyInsertElement((VisualElement) m));
                }
                builder.add(ModifyInsertWires.create(wires));
                modify(builder.build());
            }
            mouseNormal.activate();
        }

        @Override
        public void rotate() {
            ModifyMoveSelected.rotateElements(elements, raster(lastPos));
            graphicHasChanged();
        }

        @Override
        public void escapePressed() {
            mouseNormal.activate();
        }
    }

    private interface Actor {
        void interact(CircuitComponent cc, Point p, Vector posInComponent, SyncAccess modelSync);
    }

    private final class MouseControllerRun extends MouseController {
        private VisualElement draggedElement;

        private MouseControllerRun(Cursor cursor) {
            super(cursor);
        }

        @Override
        void pressed(MouseEvent e) {
            VisualElement ve = getInteractiveElementAt(e);
            if (ve != null) {
                interact(e, ve::elementPressed);
                draggedElement = ve;
            } else
                draggedElement = null;
        }

        private VisualElement getInteractiveElementAt(MouseEvent e) {
            Circuit circuit = getCircuitOrShallowCopy();
            List<VisualElement> elementList = circuit.getElementListAt(getPosVector(e), false);
            for (VisualElement ve : elementList) {
                if (ve.isInteractive())
                    return ve;
            }
            return null;
        }

        @Override
        void released(MouseEvent e) {
            if (draggedElement != null) {
                interact(e, (cc, pos, posInComponent, modelSync1) -> draggedElement.elementReleased(cc, pos, posInComponent, modelSync1));
                draggedElement = null;
            }
        }

        @Override
        void clicked(MouseEvent e) {
            VisualElement ve = getInteractiveElementAt(e);
            if (ve != null)
                interact(e, ve::elementClicked);
        }

        @Override
        boolean dragged(MouseEvent e) {
            if (draggedElement != null) {
                interact(e, (cc, pos, posInComponent, modelSync1) -> draggedElement.elementDragged(cc, pos, posInComponent, modelSync1));
                return true;
            } else
                return false;
        }

        private void interact(MouseEvent e, Actor actor) {
            Point p = new Point(e.getX(), e.getY());
            SwingUtilities.convertPointToScreen(p, CircuitComponent.this);
            actor.interact(CircuitComponent.this, p, getPosVector(e), modelSync);
        }
    }

    private final class MouseControllerResizeRect extends MouseController {
        private VisualElement element;
        private Vector startPos;

        private int rectX;
        private int rectY;
        private int rectWidth;
        private int rectHeight;

        private boolean changeNorth;
        private boolean changeSouth;
        private boolean changeWest;
        private boolean changeEast;

        private MouseControllerResizeRect(Cursor cursor) {
            super(cursor);
        }

        void activate(VisualElement element, Vector pos) {
            super.activate();
            this.element = element;
            this.startPos = raster(pos);

            setCursorForResizingRect(element, pos);

            // Get current rectangle attributes.
            rectX = element.getPos().x;
            rectY = element.getPos().y;
            rectWidth = element.getElementAttributes().get(Keys.RECT_WIDTH) * SIZE;
            rectHeight = element.getElementAttributes().get(Keys.RECT_HEIGHT) * SIZE;

            // Find which directions are being changed.
            Vector posInRect = raster(pos.sub(element.getPos()));
            changeNorth = posInRect.y <= 0;
            changeSouth = posInRect.y == rectHeight;
            changeEast = posInRect.x == 0;
            changeWest = posInRect.x == rectWidth;
        }

        /**
         * Updates the cursor for when the mouse hovers nears the border of a rectangle.
         *
         * @param rect The rectangle element.
         * @param pos  Current mouse position in circuit coordinates.
         */
        public void setCursorForResizingRect(VisualElement rect, Vector pos) {
            Vector posInRect = raster(pos.sub(rect.getPos()));
            int width = rect.getElementAttributes().get(Keys.RECT_WIDTH) * SIZE;
            int height = rect.getElementAttributes().get(Keys.RECT_HEIGHT) * SIZE;
            int cursor;
            if (posInRect.x == width) {
                if (posInRect.y <= 0) {
                    cursor = Cursor.NE_RESIZE_CURSOR;
                } else if (posInRect.y == height) {
                    cursor = Cursor.SE_RESIZE_CURSOR;
                } else {
                    cursor = Cursor.E_RESIZE_CURSOR;
                }
            } else if (posInRect.x == 0) {
                if (posInRect.y <= 0) {
                    cursor = Cursor.NW_RESIZE_CURSOR;
                } else if (posInRect.y == height) {
                    cursor = Cursor.SW_RESIZE_CURSOR;
                } else {
                    cursor = Cursor.W_RESIZE_CURSOR;
                }
            } else if (posInRect.y <= 0) {
                cursor = Cursor.N_RESIZE_CURSOR;
            } else {
                cursor = Cursor.S_RESIZE_CURSOR;
            }
            setCursor(new Cursor(cursor));
        }

        @Override
        boolean dragged(MouseEvent e) {
            ElementAttributes attributes = element.getElementAttributes();
            Vector d = raster(getPosVector(e)).sub(startPos);

            if (changeNorth) {
                rectY = element.getPos().y + d.y;
                rectHeight = attributes.get(Keys.RECT_HEIGHT) * SIZE - d.y;
            } else if (changeSouth) {
                rectHeight = attributes.get(Keys.RECT_HEIGHT) * SIZE + d.y;
            }
            if (changeEast) {
                rectX = element.getPos().x + d.x;
                rectWidth = attributes.get(Keys.RECT_WIDTH) * SIZE - d.x;
            } else if (changeWest) {
                rectWidth = attributes.get(Keys.RECT_WIDTH) * SIZE + d.x;
            }

            repaint();
            return true;
        }

        @Override
        void released(MouseEvent e) {
            // Flip rectangle vertically or horizontally if needed.
            if (rectWidth < 0) {
                rectWidth = -rectWidth;
                rectX -= rectWidth;
            }
            if (rectHeight < 0) {
                rectHeight = -rectHeight;
                rectY -= rectHeight;
            }

            // Enforce rectangle min dimensions.
            rectWidth = Math.max(rectWidth, Keys.RECT_WIDTH.getMin() * SIZE);
            rectHeight = Math.max(rectHeight, Keys.RECT_HEIGHT.getMin() * SIZE);

            ElementAttributes newAttributes = new ElementAttributes(element.getElementAttributes())
                    .set(Keys.RECT_WIDTH, rectWidth / SIZE)
                    .set(Keys.RECT_HEIGHT, rectHeight / SIZE);
            modify(new Modifications.Builder<Circuit>(Lang.get("mod_setAttributesIn_N", getToolTipName(element)))
                    .add(new ModifyAttributes(element, newAttributes))
                    .add(new ModifyMoveAndRotElement(element, new Vector(rectX, rectY), element.getRotate()))
                    .build());

            mouseNormal.activate();
        }

        @Override
        public void drawTo(Graphic gr) {
            gr.drawPolygon(new Polygon(true)
                    .add(rectX, rectY)
                    .add(rectX + rectWidth, rectY)
                    .add(rectX + rectWidth, rectY + rectHeight)
                    .add(rectX, rectY + rectHeight), Style.HIGHLIGHT);
        }
    }

    /**
     * Activate a wizard
     *
     * @param wizardNotification the wizard notification
     */
    public void activateWizard(WizardNotification wizardNotification) {
        mouseNormal.activate();
        getCircuit().clearState();
        new MouseControllerWizard(wizardNotification).activate();
    }

    /**
     * Sets the modification listener.
     *
     * @param tutorialListener is called every time the circuit is modified
     */
    public void setTutorialListener(TutorialListener tutorialListener) {
        this.tutorialListener = tutorialListener;
    }

    /**
     * Deactivate a wizard
     */
    public void deactivateWizard() {
        if (activeMouseController instanceof MouseControllerWizard) {
            MouseControllerWizard mcw = (MouseControllerWizard) activeMouseController;
            mcw.wizardNotification.closed();
        }
        mouseNormal.activate();
    }

    private final class MouseControllerWizard extends MouseController {
        private final WizardNotification wizardNotification;

        private MouseControllerWizard(WizardNotification wizardNotification) {
            super(new Cursor(Cursor.CROSSHAIR_CURSOR));
            this.wizardNotification = wizardNotification;
        }

        @Override
        void clicked(MouseEvent e) {
            Vector pos = getPosVector(e);
            SearchResult sel = getVisualElement(pos, true);
            if (sel.getVisualElement() != null)
                wizardNotification.notify(sel.getVisualElement());
        }

        @Override
        public void escapePressed() {
            wizardNotification.closed();
            mouseNormal.activate();
        }
    }

    /**
     * Interface to interact with wizards
     */
    public interface WizardNotification {
        /**
         * Called if an element is clicked
         *
         * @param clicked the element clicked
         */
        void notify(VisualElement clicked);

        /**
         * Called if the wizard is to close
         */
        void closed();
    }

    /**
     * Listener to get notified if the circuit has changed
     */
    public interface TutorialListener {
        /**
         * Called if the circuit was modified
         *
         * @param modification the modification
         */
        void modified(Modification<Circuit> modification);
    }

    private static final class SearchResult {
        private final State state;
        private final VisualElement visualElement;

        enum State {NONE, FOUND, CANCELED}

        private SearchResult(State state, VisualElement visualElement) {
            this.state = state;
            this.visualElement = visualElement;
        }

        private State getState() {
            return state;
        }

        private VisualElement getVisualElement() {
            return visualElement;
        }
    }
}

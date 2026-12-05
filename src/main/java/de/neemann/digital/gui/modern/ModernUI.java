/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.modern;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.formdev.flatlaf.util.SystemInfo;
import de.neemann.digital.draw.graphics.ColorScheme;
import de.neemann.digital.gui.components.CircuitComponent;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.UIResource;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/** Modern cross-platform desktop chrome, leaving the circuit renderer and simulator intact. */
public final class ModernUI {
    private static final Color LIGHT_INK = new Color(0x252628);
    private static final Color LIGHT_MUTED = new Color(0x73767C);
    private static final Color LIGHT_SURFACE = new Color(0xF5F5F4);
    private static final Color LIGHT_TOOLBAR = new Color(0xFAFAF9);
    private static final Color LIGHT_BORDER = new Color(0xDEDFE1);
    private static final Color LIGHT_SELECTION = new Color(0xE2E8F0);
    private static final Color LIGHT_TOOLTIP = new Color(0xFFFFFF);
    private static final Color DARK_INK = new Color(0xF2F2F7);
    private static final Color DARK_MUTED = new Color(0xA1A1AA);
    private static final Color DARK_SURFACE = new Color(0x1C1C1E);
    private static final Color DARK_TOOLBAR = new Color(0x242426);
    private static final Color DARK_BORDER = new Color(0x3A3A3C);
    private static final Color DARK_SELECTION = new Color(0x35465D);
    private static final Color DARK_TOOLTIP = new Color(0x2C2C2E);
    private static volatile boolean darkAppearance;
    private static volatile Color ink = LIGHT_INK;
    private static volatile Color muted = LIGHT_MUTED;
    private static volatile Color surface = LIGHT_SURFACE;
    private static volatile Color toolbar = LIGHT_TOOLBAR;
    private static volatile Color border = LIGHT_BORDER;
    private static volatile Color selection = LIGHT_SELECTION;
    private static volatile Color tooltip = LIGHT_TOOLTIP;
    private static final Map<String, String> LEGACY = new HashMap<>();
    private static final Properties GLYPHS = new Properties();
    private static Font iconFont;
    private static boolean installed;
    private static Timer appearanceMonitor;
    private static volatile boolean appearanceCheckInFlight;
    private static final String STYLED = "modern.windowStyled";
    private static final boolean REDUCE_MOTION = Boolean.getBoolean("digital.reduceMotion");

    static {
        String[][] pairs = {
            {"document-new.png", "square-pen"}, {"document-new-sub.png", "file-plus-2"},
            {"document-open.png", "folder-open"}, {"document-open-new.png", "folder-open"},
            {"document-save.png", "save"}, {"document-save-as.png", "save"},
            {"media-playback-start.png", "play"}, {"media-playback-start-2.png", "step-forward"},
            {"media-playback-start-T.png", "list-checks"}, {"media-seek-forward.png", "step-forward"},
            {"media-seek-forward-f.png", "skip-forward"}, {"media-skip-forward.png", "fast-forward"},
            {"media-playback-stop.png", "square"}, {"View-zoom-fit.png", "maximize"},
            {"View-zoom-in.png", "zoom-in"}, {"View-zoom-out.png", "zoom-out"},
            {"help.png", "circle-help"}, {"edit-undo.png", "undo-2"},
            {"edit-redo.png", "redo-2"}, {"delete.png", "trash-2"}
        };
        for (String[] pair : pairs) LEGACY.put(pair[0], pair[1]);
        try (InputStream font = ModernUI.class.getResourceAsStream("/modern/lucide.ttf");
             InputStream codes = ModernUI.class.getResourceAsStream("/modern/icons.properties")) {
            if (font != null && codes != null) {
                iconFont = Font.createFont(Font.TRUETYPE_FONT, font).deriveFont(19f);
                GLYPHS.load(codes);
            }
        } catch (Exception e) { throw new IllegalStateException("Cannot load the bundled icon font", e); }
    }
    private ModernUI() { }

    public static void install() {
        if (installed) return;
        installed = true;
        System.setProperty("awt.useSystemAAFontSettings", SystemInfo.isWindows ? "lcd" : "on");
        System.setProperty("swing.aatext", "true");
        if (SystemInfo.isMacOS) {
            System.setProperty("apple.laf.useScreenMenuBar", "true");
            System.setProperty("apple.awt.application.name", "Digital");
        } else if (SystemInfo.isWindows) {
            System.setProperty("flatlaf.useWindowDecorations", "true");
        }
        applyAppearance(detectSystemDarkAppearance());
        UIManager.put("defaultFont", pickPlatformUIFont());
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 14);
        UIManager.put("TextComponent.arc", 14);
        UIManager.put("Component.focusWidth", 2);
        UIManager.put("Component.focusColor", new Color(0x92B9F4));
        UIManager.put("Component.minimumWidth", 72);
        UIManager.put("Button.minimumHeight", 34);
        UIManager.put("ToggleButton.minimumHeight", 34);
        UIManager.put("TextField.minimumHeight", 34);
        UIManager.put("FormattedTextField.minimumHeight", 34);
        UIManager.put("PasswordField.minimumHeight", 34);
        UIManager.put("ComboBox.minimumHeight", 34);
        UIManager.put("Spinner.minimumHeight", 34);
        UIManager.put("Button.margin", new Insets(7, 14, 7, 14));
        UIManager.put("OptionPane.messageAreaBorder", new EmptyBorder(4, 4, 12, 4));
        UIManager.put("OptionPane.buttonAreaBorder", new EmptyBorder(8, 0, 0, 0));
        UIManager.put("OptionPane.maxCharactersPerLineCount", 72);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabArc", 12);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("TabbedPane.tabInsets", new Insets(6, 14, 6, 14));
        UIManager.put("Table.rowHeight", 30);
        UIManager.put("Table.showHorizontalLines", false);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.intercellSpacing", new Dimension(0, 0));
        UIManager.put("TableHeader.height", 32);
        UIManager.put("ProgressBar.arc", 999);
        UIManager.put("ProgressBar.horizontalSize", new Dimension(146, 8));
        UIManager.put("PopupMenu.borderCornerRadius", 12);
        UIManager.put("PopupMenu.dropShadowPainted", true);
        UIManager.put("MenuItem.selectionType", "underline");
        UIManager.put("Tree.selectionArc", 10);
        UIManager.put("Tree.rowHeight", 32);
        UIManager.put("Tree.paintLines", false);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.trackArc", 999);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("SplitPaneDivider.gripDotCount", 0);
        UIManager.put("ToolTip.border", new EmptyBorder(8, 10, 8, 10));
        applyPaletteDefaults();

        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event instanceof WindowEvent windowEvent
                    && windowEvent.getID() == WindowEvent.WINDOW_OPENED) {
                styleWindow(windowEvent.getWindow());
            } else if (event instanceof ContainerEvent containerEvent
                    && containerEvent.getID() == ContainerEvent.COMPONENT_ADDED) {
                styleComponentTree(containerEvent.getChild());
            }
        }, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.CONTAINER_EVENT_MASK);
        for (Window window : Window.getWindows()) styleWindow(window);
        startAppearanceMonitor();
    }

    /** Returns the user-configured UI scale factor from Settings (e.g. 1.0, 1.25, 1.5, 2.0). */
    public static float uiScale() {
        try {
            int pct = de.neemann.digital.gui.Settings.getInstance()
                    .get(de.neemann.digital.core.element.Keys.SETTINGS_FONT_SCALING);
            return Math.max(0.75f, Math.min(3.0f, pct / 100.0f));
        } catch (Throwable ignored) {
            return 1.0f;
        }
    }

    public static int scaled(int px) {
        return Math.max(1, Math.round(px * uiScale()));
    }

    public static float scaledFont(float pt) {
        return Math.max(9f, pt * uiScale());
    }

    /** Re-applies UI font and control scaling live after changing scale in Settings. */
    public static void applyUiScale() {
        applyPaletteDefaults();
        // Keep UIDefaults at unscaled base values because FlatLaf's UIScale
        // automatically scales them proportionally to defaultFont.
        UIManager.put("Button.minimumHeight", 34);
        UIManager.put("ToggleButton.minimumHeight", 34);
        UIManager.put("TextField.minimumHeight", 34);
        UIManager.put("FormattedTextField.minimumHeight", 34);
        UIManager.put("PasswordField.minimumHeight", 34);
        UIManager.put("ComboBox.minimumHeight", 34);
        UIManager.put("Spinner.minimumHeight", 34);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("Table.rowHeight", 30);
        UIManager.put("TableHeader.height", 32);
        UIManager.put("Tree.rowHeight", 32);
        // Compensate for FlatLaf UIScale multiplying ScrollBar.width by font scale
        UIManager.put("ScrollBar.width", Math.max(6, Math.round(10f / Math.max(1.0f, uiScale()))));
        if (!GraphicsEnvironment.isHeadless()) {
            FlatLaf.updateUI();
            for (Window window : Window.getWindows()) {
                refreshAppearance(window);
                window.revalidate();
                window.repaint();
            }
        }
        for (Runnable r : TOUCH_MODE_LISTENERS) {
            try { r.run(); } catch (Throwable ignored) { }
        }
    }

    private static Font pickPlatformUIFont() {
        int fontSize = Math.max(10, Math.round(13f * uiScale()));
        if (SystemInfo.isMacOS)
            return new Font(".AppleSystemUIFont", Font.PLAIN, fontSize);
        boolean zh = isChinese();
        String[] candidates;
        if (SystemInfo.isWindows) {
            // Always prefer Microsoft YaHei UI / 微软雅黑 on Windows so CJK text
            // renders smoothly instead of falling back to jagged SimSun (宋体).
            // Check both English and localized font family names because Chinese
            // Windows reports "微软雅黑" under the default Locale.
            candidates = new String[]{"Microsoft YaHei UI", "微软雅黑 UI", "Microsoft YaHei", "微软雅黑", "Segoe UI", "SansSerif"};
        } else {
            candidates = zh
                    ? new String[]{"Noto Sans CJK SC", "WenQuanYi Micro Hei", "Inter", "Ubuntu", "SansSerif"}
                    : new String[]{"Inter", "Ubuntu", "Noto Sans", "DejaVu Sans", "SansSerif"};
        }
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        String[] localNames = ge.getAvailableFontFamilyNames();
        String[] enNames = ge.getAvailableFontFamilyNames(Locale.ENGLISH);
        for (String name : candidates) {
            for (String avail : localNames) {
                if (avail.equalsIgnoreCase(name))
                    return new Font(avail, Font.PLAIN, fontSize);
            }
            for (String avail : enNames) {
                if (avail.equalsIgnoreCase(name))
                    return new Font(avail, Font.PLAIN, fontSize);
            }
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, fontSize);
    }

    /** Platform-appropriate primary shortcut hint (e.g. ⌘K on macOS, Ctrl+K on Windows/Linux). */
    public static String shortcutHint(String key) {
        return SystemInfo.isMacOS ? ("\u2318" + key) : ("Ctrl+" + key);
    }

    /**
     * Detects OS dark appearance on macOS, Windows 10/11, and Linux (GNOME/GTK).
     */
    private static boolean detectSystemDarkAppearance() {
        String forced = System.getProperty("apple.awt.application.appearance", "").toLowerCase(Locale.ROOT);
        if (forced.isEmpty())
            forced = System.getProperty("digital.appearance", "").toLowerCase(Locale.ROOT);
        if (forced.contains("dark")) return true;
        if (forced.contains("light")) return false;

        if (SystemInfo.isMacOS) {
            String out = runShortCommand("/usr/bin/defaults", "read", "-g", "AppleInterfaceStyle");
            return out != null && out.toLowerCase(Locale.ROOT).contains("dark");
        }
        if (SystemInfo.isWindows) {
            String out = runShortCommand("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme");
            return out != null && out.toLowerCase(Locale.ROOT).contains("0x0");
        }
        // Linux: freedesktop/GNOME color-scheme or GTK_THEME
        String gtkTheme = System.getenv("GTK_THEME");
        if (gtkTheme != null && gtkTheme.toLowerCase(Locale.ROOT).contains("dark"))
            return true;
        String out = runShortCommand("gsettings", "get", "org.gnome.desktop.interface", "color-scheme");
        return out != null && out.toLowerCase(Locale.ROOT).contains("dark");
    }

    private static String runShortCommand(String... cmd) {
        Process process = null;
        try {
            process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            if (!process.waitFor(400, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return null;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return process.exitValue() == 0 ? output : null;
        } catch (InterruptedException ignored) {
            if (process != null) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException ignored) {
            if (process != null) process.destroyForcibly();
            return null;
        }
    }

    private static void startAppearanceMonitor() {
        if (GraphicsEnvironment.isHeadless()) return;
        appearanceMonitor = new Timer(5000, event -> {
            if (appearanceCheckInFlight) return;
            appearanceCheckInFlight = true;
            Thread detector = new Thread(() -> {
                boolean dark = detectSystemDarkAppearance();
                SwingUtilities.invokeLater(() -> {
                    appearanceCheckInFlight = false;
                    if (dark != darkAppearance) applyAppearance(dark);
                });
            }, "Digital-appearance-monitor");
            detector.setDaemon(true);
            detector.start();
        });
        appearanceMonitor.setRepeats(true);
        appearanceMonitor.start();
    }

    private static void applyAppearance(boolean dark) {
        darkAppearance = dark;
        // FlatMacDarkLaf / FlatMacLightLaf are pure Java FlatLaf themes and render
        // the exact same modern style consistently across macOS, Windows, and Linux.
        if (dark) FlatMacDarkLaf.setup();
        else FlatMacLightLaf.setup();
        ColorScheme.setSystemAppearanceDark(dark);
        ink = dark ? DARK_INK : LIGHT_INK;
        muted = dark ? DARK_MUTED : LIGHT_MUTED;
        surface = dark ? DARK_SURFACE : LIGHT_SURFACE;
        toolbar = dark ? DARK_TOOLBAR : LIGHT_TOOLBAR;
        border = dark ? DARK_BORDER : LIGHT_BORDER;
        selection = dark ? DARK_SELECTION : LIGHT_SELECTION;
        tooltip = dark ? DARK_TOOLTIP : LIGHT_TOOLTIP;
        applyPaletteDefaults();
        if (!GraphicsEnvironment.isHeadless()) {
            FlatLaf.updateUI();
            for (Window window : Window.getWindows()) refreshAppearance(window);
        }
    }

    private static void applyPaletteDefaults() {
        UIManager.put("defaultFont", pickPlatformUIFont());
        UIManager.put("Panel.background", surface);
        UIManager.put("Label.foreground", ink);
        UIManager.put("Component.borderColor", border);
        UIManager.put("Tree.background", surface);
        UIManager.put("Tree.selectionBackground", selection);
        UIManager.put("Tree.selectionForeground", ink);
        UIManager.put("ToolTip.background", tooltip);
        UIManager.put("ScrollBar.width", Math.max(6, Math.round(10f / Math.max(1.0f, uiScale()))));
        // Eliminate light 1px top hairline border on Windows dark mode title bars
        UIManager.put("TitlePane.background", toolbar);
        UIManager.put("TitlePane.inactiveBackground", toolbar);
        UIManager.put("TitlePane.foreground", ink);
        UIManager.put("TitlePane.inactiveForeground", muted);
        UIManager.put("TitlePane.unifiedBackground", true);
        UIManager.put("TitlePane.borderColor", darkAppearance ? toolbar : border);
        UIManager.put("RootPane.activeBorderColor", border);
        UIManager.put("RootPane.inactiveBorderColor", darkAppearance ? toolbar : border);
    }

    private static void refreshAppearance(Component component) {
        if (component instanceof JRootPane root && SystemInfo.isWindows) {
            root.putClientProperty("JRootPane.titleBarBackground", toolbar);
            root.putClientProperty("JRootPane.titleBarForeground", ink);
        }
        if (component instanceof JToolBar bar) {
            bar.setBackground(toolbar);
            for (Component child : bar.getComponents()) styleToolbarChild(child);
        } else if (component instanceof JScrollBar sb) {
            int w = isTouchMode() ? 12 : 10;
            sb.setPreferredSize(sb.getOrientation() == JScrollBar.VERTICAL
                    ? new Dimension(w, 0) : new Dimension(0, w));
        } else if (component instanceof JPanel panel
                && Boolean.TRUE.equals(panel.getClientProperty("modern.sidebar"))) {
            boolean nativeVibrancy = Vibrancy.isAvailable();
            panel.setBackground(nativeVibrancy ? new Color(0, 0, 0, 0) : surface);
            int sidebarW = scaled(252);
            panel.setPreferredSize(new Dimension(sidebarW, 500));
            if (panel.getParent() instanceof JSplitPane sp && panel.isVisible()) {
                int maxW = Math.max(220, sp.getWidth() - 420);
                sp.setDividerLocation(Math.min(sidebarW, maxW));
            }
        } else if (component instanceof JPanel panel
                && Boolean.TRUE.equals(panel.getClientProperty("modern.toolbarPanel"))) {
            panel.setBackground(toolbar);
        } else if (component instanceof JPanel panel
                && Boolean.TRUE.equals(panel.getClientProperty("modern.surfacePanel"))) {
            panel.setBackground(surface);
            if (panel.getBorder() instanceof TitledBorder titled)
                titled.setTitleColor(muted);
        } else if (component instanceof JLabel label) {
            if (Boolean.TRUE.equals(label.getClientProperty("modern.brand"))) {
                label.setForeground(ink);
            } else if (Boolean.TRUE.equals(label.getClientProperty("modern.muted"))) {
                label.setForeground(muted);
            }
            Object baseObj = label.getClientProperty("modern.fontBase");
            if (baseObj instanceof Float basePt) {
                label.setFont(label.getFont().deriveFont(label.getFont().getStyle(), scaledFont(basePt)));
            }
            if (Boolean.TRUE.equals(label.getClientProperty("modern.status"))) {
                label.setBorder(new EmptyBorder(scaled(7), scaled(18), scaled(8), scaled(18)));
                label.setPreferredSize(new Dimension(scaled(100), scaled(32)));
            }
        } else if (component instanceof JTextField tf
                && Boolean.TRUE.equals(tf.getClientProperty("modern.sidebarSearch"))) {
            tf.setPreferredSize(new Dimension(scaled(160), scaled(36)));
            tf.putClientProperty("JTextField.leadingIcon", icon("search"));
        } else if (component instanceof JTree tree) {
            tree.repaint();
        } else if (component instanceof CircuitComponent canvas) {
            canvas.graphicHasChanged();
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) refreshAppearance(child);
        }
    }

    public static boolean isDarkAppearance() { return darkAppearance; }
    public static Color ink() { return ink; }
    public static Color muted() { return muted; }
    public static Color surface() { return surface; }
    public static Color toolbarColor() { return toolbar; }
    public static Color borderColor() { return border; }
    public static Color selectionColor() { return selection; }
    public static Color tooltipColor() { return tooltip; }

    /** Colors used by the sidebar renderer, which paints outside FlatLaf UI delegates. */
    public static Color sidebarRowText(boolean selected) {
        if (selected) return darkAppearance ? new Color(0xF8FAFC) : new Color(0x1F2937);
        return ink;
    }

    public static Color sidebarHoverFill() {
        return darkAppearance ? new Color(0x343438) : new Color(0xFF, 0xFF, 0xFF, 220);
    }

    public static Color sidebarHoverShadow(int alpha) {
        return new Color(0, 0, 0, alpha);
    }

    /** Apply the shared modern surface rules to a complete window. */
    public static void styleWindow(Window window) {
        if (!(window instanceof RootPaneContainer rootContainer)) return;
        JRootPane root = rootContainer.getRootPane();
        if (Boolean.TRUE.equals(root.getClientProperty(STYLED))) return;
        root.putClientProperty(STYLED, true);
        if (SystemInfo.isMacOS) {
            root.putClientProperty("apple.awt.transparentTitleBar", false);
            root.putClientProperty("apple.awt.windowTitleVisible", true);
            root.putClientProperty("apple.awt.fullWindowContent", false);
        }
        if (window instanceof Dialog) {
            root.setBorder(new EmptyBorder(14, 16, 16, 16));
            window.setBackground(surface);
        }
        styleComponentTree(rootContainer.getContentPane());
        JButton primary = root.getDefaultButton();
        if (primary != null) {
            primary.putClientProperty("modern.primary", true);
            primary.putClientProperty("JButton.buttonType", "roundRect");
        }
        animateWindowIn(window, root);
    }

    public static void styleComponentTree(Component component) {
        if (component == null) return;
        if (component instanceof JComponent jc
                && !Boolean.TRUE.equals(jc.getClientProperty(STYLED))) {
            jc.putClientProperty(STYLED, true);
            styleComponent(jc);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) styleComponentTree(child);
        }
    }

    private static void styleComponent(JComponent component) {
        if (component instanceof JButton button) {
            button.putClientProperty("JButton.buttonType", "roundRect");
            button.setRolloverEnabled(true);
            button.setFocusPainted(true);
            if (button.getMargin() == null || button.getMargin() instanceof UIResource)
                button.setMargin(new Insets(7, 14, 7, 14));
        } else if (component instanceof JToggleButton button) {
            button.putClientProperty("JButton.buttonType", "roundRect");
            button.setRolloverEnabled(true);
        } else if (component instanceof JTextComponent text) {
            text.putClientProperty("JComponent.roundRect", true);
            Insets margin = text.getMargin();
            if (margin == null || margin instanceof UIResource)
                text.setMargin(new Insets(6, 9, 6, 9));
        } else if (component instanceof JComboBox<?>) {
            component.putClientProperty("JComponent.roundRect", true);
        } else if (component instanceof JSpinner spinner) {
            spinner.putClientProperty("JComponent.roundRect", true);
        } else if (component instanceof JTable table) {
            table.setRowHeight(Math.max(30, table.getRowHeight()));
            table.setShowHorizontalLines(false);
            table.setShowVerticalLines(false);
            table.setIntercellSpacing(new Dimension(0, 0));
            table.setFillsViewportHeight(true);
        } else if (component instanceof JTableHeader header) {
            header.setReorderingAllowed(false);
        } else if (component instanceof JTree tree) {
            tree.setRowHeight(Math.max(30, tree.getRowHeight()));
            tree.putClientProperty("JTree.wideSelection", true);
        } else if (component instanceof JTabbedPane tabs) {
            tabs.putClientProperty("JTabbedPane.tabType", "card");
            tabs.putClientProperty("JTabbedPane.showTabSeparators", false);
            tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        } else if (component instanceof JScrollPane scroll) {
            if (scroll.getBorder() == null || scroll.getBorder() instanceof UIResource)
                scroll.setBorder(UIManager.getBorder("ScrollPane.border"));
            int sbW = isTouchMode() ? 12 : 10;
            if (scroll.getVerticalScrollBar() != null) {
                scroll.getVerticalScrollBar().setUnitIncrement(18);
                scroll.getVerticalScrollBar().setPreferredSize(new Dimension(sbW, 0));
            }
            if (scroll.getHorizontalScrollBar() != null) {
                scroll.getHorizontalScrollBar().setUnitIncrement(18);
                scroll.getHorizontalScrollBar().setPreferredSize(new Dimension(0, sbW));
            }
        } else if (component instanceof JSplitPane split) {
            split.setContinuousLayout(true);
            split.setDividerSize(Math.max(1, split.getDividerSize()));
            split.setOpaque(!Vibrancy.isAvailable());
        } else if (component instanceof JProgressBar progress) {
            progress.putClientProperty("JProgressBar.largeHeight", false);
            progress.setBorderPainted(false);
        } else if (component instanceof JPanel panel) {
            if (panel.getBackground() instanceof UIResource) {
                panel.setBackground(surface);
                panel.putClientProperty("modern.surfacePanel", true);
            }
            if (panel.getBorder() instanceof TitledBorder titled) {
                titled.setTitleColor(muted);
                titled.setTitleFont(panel.getFont().deriveFont(Font.BOLD));
                panel.putClientProperty("modern.surfacePanel", true);
            }
        }
    }

    private static void animateWindowIn(Window window, JRootPane root) {
        if (REDUCE_MOTION || GraphicsEnvironment.isHeadless() || !window.isShowing()
                || Boolean.TRUE.equals(root.getClientProperty("modern.animatedIn"))) return;
        if (SystemInfo.isMacOS) return;
        root.putClientProperty("modern.animatedIn", true);
        GraphicsDevice device = window.getGraphicsConfiguration().getDevice();
        if (!device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) return;
        try {
            window.setOpacity(0f);
            long started = System.nanoTime();
            Timer timer = new Timer(1000 / 60, null);
            timer.addActionListener(event -> {
                float t = Math.min(1f, (System.nanoTime() - started) / 180_000_000f);
                float eased = 1f - (1f - t) * (1f - t) * (1f - t);
                try { window.setOpacity(eased); } catch (RuntimeException ignored) { timer.stop(); }
                if (t >= 1f || !window.isDisplayable()) timer.stop();
            });
            timer.start();
        } catch (RuntimeException ignored) {
            // Styling remains fully functional without the fade.
        }
    }

    public static void applyQualityRenderingHints(Graphics2D graphics) {
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    public static Icon legacyIcon(String filename) {
        String key = LEGACY.get(filename);
        return key == null || iconFont == null ? null : icon(key);
    }

    public static Icon componentIcon(Icon source) {
        return componentIcon(source, 30, 26);
    }

    public static Icon componentIcon(Icon source, int boxWidth, int boxHeight) {
        if (source == null) return null;
        return new Icon() {
            public int getIconWidth() { return scaled(boxWidth); }
            public int getIconHeight() { return scaled(boxHeight); }
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                int srcW = source.getIconWidth();
                int srcH = source.getIconHeight();
                if (srcW <= 0 || srcH <= 0) return;
                int w = scaled(boxWidth);
                int h = scaled(boxHeight);
                int maxW = Math.max(1, w - scaled(4));
                int maxH = Math.max(1, h - scaled(2));
                Graphics2D g = (Graphics2D) graphics.create();
                double scale = Math.min((double) maxW / srcW, (double) maxH / srcH);
                g.translate(x + (w - srcW * scale) / 2.0,
                            y + (h - srcH * scale) / 2.0);
                g.scale(scale, scale);
                applyQualityRenderingHints(g);
                source.paintIcon(c, g, 0, 0);
                g.dispose();
            }
        };
    }

    public static Icon icon(String name) {
        return icon(name, scaled(20));
    }

    public static Icon icon(String name, int size) {
        final String code = GLYPHS.getProperty(name);
        if (code == null || iconFont == null) throw new IllegalArgumentException("Missing icon: " + name);
        final String glyph = String.valueOf((char) Integer.parseInt(code, 16));
        final Font sizedFont = size == 20 ? iconFont : iconFont.deriveFont((float) Math.max(12, size - 1));
        return new Icon() {
            public int getIconWidth() { return size; }
            public int getIconHeight() { return size; }
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                applyQualityRenderingHints(g);
                g.setFont(sizedFont);
                Color disabledColor = darkAppearance ? new Color(0x5A5A5E) : new Color(0xB8BABD);
                g.setColor(c == null ? ink : (c.isEnabled() ? c.getForeground() : disabledColor));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(glyph, x + (size - fm.stringWidth(glyph)) / 2, y + (size - fm.getHeight()) / 2 + fm.getAscent());
                g.dispose();
            }
        };
    }

    public static void decorate(JFrame frame, JToolBar bar, JLabel status) {
        decorate(frame, bar, status, null, null);
    }

    public static JComponent decorate(JFrame frame, JToolBar bar, JLabel status, Action settingsAction, AbstractButton inspectorToggle) {
        if (SystemInfo.isMacOS) {
            frame.getRootPane().putClientProperty("apple.awt.transparentTitleBar", false);
            frame.getRootPane().putClientProperty("apple.awt.windowTitleVisible", true);
            frame.getRootPane().putClientProperty("apple.awt.fullWindowContent", false);
        } else if (SystemInfo.isWindows && frame.getRootPane() != null) {
            frame.getRootPane().putClientProperty("JRootPane.titleBarBackground", toolbar);
            frame.getRootPane().putClientProperty("JRootPane.titleBarForeground", ink);
        }
        boolean nativeVibrancy = Vibrancy.isAvailable();
        if (nativeVibrancy) {
            frame.getRootPane().setOpaque(false);
            frame.getLayeredPane().setOpaque(false);
            frame.getLayeredPane().setBackground(new Color(0, 0, 0, 0));
            if (frame.getContentPane() instanceof JComponent contentPane) {
                contentPane.setOpaque(false);
                contentPane.setBackground(new Color(0, 0, 0, 0));
            }
        } else if (frame.getContentPane() instanceof JComponent contentPane) {
            contentPane.setOpaque(true);
            contentPane.setBackground(surface);
        }
        bar.setFloatable(false);
        bar.setOpaque(true);
        bar.putClientProperty("modern.toolbar", true);
        bar.setBackground(toolbar);
        bar.setBorder(new EmptyBorder(10, 12, 10, 4));
        for (Component c : bar.getComponents()) styleToolbarChild(c);
        bar.addContainerListener(new ContainerAdapter() {
            @Override public void componentAdded(ContainerEvent e) { styleToolbarChild(e.getChild()); }
        });
        JLabel brand = new JLabel("Digital");
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, scaledFont(16f)));
        brand.putClientProperty("modern.brand", true);
        brand.putClientProperty("modern.fontBase", 16f);
        brand.setForeground(ink);
        brand.setBorder(new EmptyBorder(0, 8, 0, 22));
        bar.add(brand, 1);

        // Pin utility actions (Touch, Inspector, Settings) in a dedicated right
        // toolbar so they are never pushed off-screen by narrow windows or history items.
        JToolBar trailingBar = new JToolBar();
        trailingBar.setFloatable(false);
        trailingBar.setOpaque(true);
        trailingBar.putClientProperty("modern.toolbar", true);
        trailingBar.setBackground(toolbar);
        trailingBar.setBorder(new EmptyBorder(10, 4, 10, 12));
        trailingBar.addContainerListener(new ContainerAdapter() {
            @Override public void componentAdded(ContainerEvent e) { styleToolbarChild(e.getChild()); }
        });

        JToggleButton touchBtn = new JToggleButton(icon("hand"), isTouchMode());
        String touchTip = words("触控模式（大热区 · 长按右键 · 悬浮按钮）", "Touch Mode (Larger targets · Long-press menu · Floating bar)");
        touchBtn.setToolTipText(touchTip);
        touchBtn.getAccessibleContext().setAccessibleName(words("触控模式", "Touch Mode"));
        touchBtn.addActionListener(e -> setTouchMode(touchBtn.isSelected()));
        addTouchModeListener(() -> {
            if (touchBtn.isSelected() != isTouchMode()) touchBtn.setSelected(isTouchMode());
            for (Component c : bar.getComponents()) styleToolbarChild(c);
            for (Component c : trailingBar.getComponents()) styleToolbarChild(c);
            bar.revalidate();
            bar.repaint();
            trailingBar.revalidate();
            trailingBar.repaint();
        });
        trailingBar.add(touchBtn);
        if (inspectorToggle != null) {
            trailingBar.add(inspectorToggle);
        }
        if (settingsAction != null) {
            JButton settingsBtn = new JButton(icon("settings"));
            String tip = settingsAction.getValue(Action.NAME) != null
                    ? settingsAction.getValue(Action.NAME).toString()
                    : words("设置", "Settings");
            settingsBtn.setToolTipText(tip);
            settingsBtn.getAccessibleContext().setAccessibleName(tip);
            settingsBtn.addActionListener(settingsAction);
            trailingBar.add(settingsBtn);
        }

        JPanel toolbarContainer = new JPanel(new BorderLayout());
        toolbarContainer.putClientProperty("modern.toolbarPanel", true);
        toolbarContainer.setOpaque(true);
        toolbarContainer.setBackground(toolbar);
        toolbarContainer.add(bar, BorderLayout.CENTER);
        toolbarContainer.add(trailingBar, BorderLayout.EAST);

        status.setBorder(new EmptyBorder(scaled(7), scaled(18), scaled(8), scaled(18)));
        status.setFont(status.getFont().deriveFont(scaledFont(11f)));
        status.putClientProperty("modern.muted", true);
        status.putClientProperty("modern.status", true);
        status.putClientProperty("modern.fontBase", 11f);
        status.setForeground(muted);
        status.setPreferredSize(new Dimension(scaled(100), scaled(32)));
        status.setText(words("就绪   ·   选择组件开始搭建电路", "Ready   ·   Choose a component to start building"));
        return toolbarContainer;
    }

    /**
     * Makes the canvas fill the workspace while keeping status text available
     * as a small, non-blocking overlay at the bottom-left and optional overlay
     * widgets (such as the inline find bar) at the top-right.
     */
    private static volatile boolean touchMode = java.util.prefs.Preferences.userNodeForPackage(ModernUI.class)
            .getBoolean("touchMode", false);
    private static final java.util.List<Runnable> TOUCH_MODE_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static boolean isTouchMode() {
        return touchMode;
    }

    public static void setTouchMode(boolean enabled) {
        if (touchMode == enabled) return;
        touchMode = enabled;
        try {
            java.util.prefs.Preferences.userNodeForPackage(ModernUI.class).putBoolean("touchMode", enabled);
        } catch (Throwable ignored) { }
        for (Runnable r : TOUCH_MODE_LISTENERS) {
            try { r.run(); } catch (Throwable ignored) { }
        }
    }

    public static void addTouchModeListener(Runnable listener) {
        if (listener != null) TOUCH_MODE_LISTENERS.add(listener);
    }

    public static JComponent createCanvasWorkspace(JComponent canvas, JLabel status, JComponent topOverlay) {
        return createCanvasWorkspace(canvas, status, topOverlay, null);
    }

    public static JComponent createCanvasWorkspace(JComponent canvas, JLabel status, JComponent topOverlay, JComponent bottomRightOverlay) {
        JPanel workspace = new JPanel(null) {
            @Override
            public void doLayout() {
                canvas.setBounds(0, 0, getWidth(), getHeight());
                Dimension preferred = status.getPreferredSize();
                int width = Math.min(getWidth(), Math.max(1, preferred.width));
                int height = Math.min(getHeight(), Math.max(1, preferred.height));
                status.setBounds(0, getHeight() - height, width, height);
                if (topOverlay != null && topOverlay.isVisible()) {
                    Dimension ov = topOverlay.getPreferredSize();
                    int ow = Math.min(getWidth() - 24, ov.width);
                    int oh = ov.height;
                    topOverlay.setBounds(Math.max(12, getWidth() - ow - 14), 12, ow, oh);
                }
                if (bottomRightOverlay != null && bottomRightOverlay.isVisible()) {
                    Dimension bv = bottomRightOverlay.getPreferredSize();
                    int bw = Math.min(getWidth() - 24, bv.width);
                    int bh = bv.height;
                    bottomRightOverlay.setBounds(Math.max(12, getWidth() - bw - 14), Math.max(12, getHeight() - bh - 14), bw, bh);
                }
            }
        };
        workspace.setOpaque(false);
        status.setOpaque(false);
        if (topOverlay != null) {
            workspace.add(topOverlay);
        }
        if (bottomRightOverlay != null) {
            workspace.add(bottomRightOverlay);
        }
        workspace.add(status);
        workspace.add(canvas);
        return workspace;
    }

    public static JComponent createCanvasWorkspace(JComponent canvas, JLabel status) {
        return createCanvasWorkspace(canvas, status, null, null);
    }

    public static void styleToolbarChild(Component c) {
        if (c instanceof AbstractButton) {
            AbstractButton b = (AbstractButton) c;
            b.setUI(new MotionButtonUI());
            boolean touch = isTouchMode();
            boolean primary = Boolean.TRUE.equals(b.getClientProperty("modern.primary"));
            int vPad = touch ? 10 : 8;
            int hPad = primary ? (touch ? 16 : 14) : (touch ? 11 : 9);
            b.setMargin(new Insets(vPad, hPad, vPad, hPad));
            b.setBorder(new EmptyBorder(vPad, hPad, vPad, hPad));
            b.setIconTextGap(6);
            b.setForeground(primary ? primaryText() : ink);
            b.setOpaque(false);
            b.setContentAreaFilled(false);
            b.setRolloverEnabled(true);
            b.setFocusPainted(false);
            int height = scaled(touch ? 42 : 36);
            int width;
            if (primary) {
                // Compute width dynamically from actual text + icon metrics so
                // labels like "启动仿真" / "停止仿真" never truncate with ellipsis.
                b.setPreferredSize(null);
                b.setMinimumSize(null);
                b.setMaximumSize(null);
                Dimension natural = b.getPreferredSize();
                width = Math.max(scaled(touch ? 132 : 122), natural.width + 8);
            } else {
                width = scaled(touch ? 44 : 38);
            }
            b.setPreferredSize(new Dimension(width, height));
            b.setMinimumSize(new Dimension(width, height));
            b.setMaximumSize(new Dimension(width, height));
            if (b.getAccessibleContext().getAccessibleName() == null)
                b.getAccessibleContext().setAccessibleName(b.getToolTipText());
        } else if (c instanceof JToolBar.Separator) {
            ((JToolBar.Separator) c).setSeparatorSize(new Dimension(isTouchMode() ? 16 : 14, 24));
        }
    }

    /** Styles a transparent icon/mini button with the shared MotionButtonUI hover/press pill feedback. */
    public static void styleGhostButton(AbstractButton b) {
        b.putClientProperty("modern.ghost", true);
        b.setUI(new MotionButtonUI());
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setRolloverEnabled(true);
        b.setFocusPainted(false);
    }

    public static void decorateSidebar(JPanel panel, JPanel field, JTextField search, JButton clear, JTree tree) {
        panel.setMinimumSize(new Dimension(0, 0));
        panel.setPreferredSize(new Dimension(scaled(252), 500));
        panel.setBorder(new EmptyBorder(20, 14, 12, 14));
        boolean nativeVibrancy = Vibrancy.isAvailable();
        Color sidebarBackground = nativeVibrancy
                ? new Color(0, 0, 0, 0)
                : surface;
        panel.putClientProperty("modern.translucentSurface", true);
        panel.putClientProperty("modern.sidebar", true);
        panel.setOpaque(!nativeVibrancy);
        panel.setBackground(sidebarBackground);
        field.setOpaque(false);
        search.setBorder(UIManager.getBorder("TextField.border"));
        search.putClientProperty("modern.sidebarSearch", true);
        search.putClientProperty("JTextField.placeholderText", words("搜索组件… (" + shortcutHint("K") + ")", "Search components… (" + shortcutHint("K") + ")"));
        search.putClientProperty("JTextField.leadingIcon", icon("search"));
        search.getAccessibleContext().setAccessibleName(words("搜索组件", "Search components"));
        search.setPreferredSize(new Dimension(scaled(160), scaled(36)));
        clear.setText(null);
        clear.setIcon(icon("x"));
        clear.setToolTipText(words("清除搜索", "Clear search"));
        clear.getAccessibleContext().setAccessibleName(words("清除搜索", "Clear search"));
        styleToolbarChild(clear);
        field.remove(clear);
        search.putClientProperty("JTextField.showClearButton", true);
        JPanel heading = new JPanel(new BorderLayout(0, 14));
        heading.setOpaque(false);
        JLabel title = new JLabel(words("组件库", "Components"));
        title.putClientProperty("modern.brand", true);
        title.putClientProperty("modern.fontBase", 14f);
        title.setFont(title.getFont().deriveFont(Font.BOLD, scaledFont(14f)));
        title.setForeground(ink);
        heading.add(title, BorderLayout.NORTH);
        heading.add(field, BorderLayout.CENTER);
        heading.setBorder(new EmptyBorder(0, 2, 18, 2));
        panel.add(heading, BorderLayout.NORTH);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(false);
        tree.setRowHeight(scaled(isTouchMode() ? 40 : 34));
        addTouchModeListener(() -> {
            tree.setRowHeight(scaled(isTouchMode() ? 40 : 34));
            tree.revalidate();
            tree.repaint();
        });
        tree.setBorder(new EmptyBorder(0, 0, 12, 0));
        tree.putClientProperty("JTree.wideSelection", true);
        tree.setOpaque(false);
        JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, tree);
        scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        scroll.setOpaque(!nativeVibrancy);
        scroll.setBackground(sidebarBackground);
        scroll.getViewport().setOpaque(!nativeVibrancy);
        scroll.getViewport().setBackground(sidebarBackground);
        JLabel hint = new JLabel(words("单击或拖拽组件到画布放置", "Click or drag a component to place"));
        hint.setFont(hint.getFont().deriveFont(scaledFont(11f)));
        hint.putClientProperty("modern.muted", true);
        hint.putClientProperty("modern.fontBase", 11f);
        hint.setForeground(muted);
        hint.setBorder(new EmptyBorder(14, 2, 0, 0));
        panel.add(hint, BorderLayout.SOUTH);
        Vibrancy.apply(panel, Vibrancy.STYLE_SIDEBAR, 0.0);
    }

    public static boolean isReduceMotion() {
        return REDUCE_MOTION;
    }

    public static void setSidebarVisible(JSplitPane split, boolean visible) {
        Timer old = (Timer) split.getClientProperty("modern.animation");
        if (old != null) old.stop();

        if (visible) split.getLeftComponent().setVisible(true);

        int from = Math.max(0, split.getDividerLocation());
        if (!visible && from <= 0) {
            Object last = split.getClientProperty("modern.sidebarWidth");
            if (last instanceof Integer) from = (Integer) last;
        }
        if (!visible && from > 20) split.putClientProperty("modern.sidebarWidth", from);

        Object saved = split.getClientProperty("modern.sidebarWidth");
        int desired = saved instanceof Integer ? Math.max((Integer) saved, scaled(252)) : scaled(252);
        int to = visible ? Math.min(desired, Math.max(220, split.getWidth() - 420)) : 0;

        if (REDUCE_MOTION || !split.isShowing()) {
            split.setDividerLocation(to);
            split.getLeftComponent().setVisible(visible);
            return;
        }
        final long start = System.nanoTime();
        final int fromFinal = from;
        Timer timer = new Timer(1000 / 60, null);
        timer.addActionListener(e -> {
            double t = Math.min(1, (System.nanoTime() - start) / 220_000_000.0);
            double ease = 1 - Math.pow(1 - t, 3);
            split.setDividerLocation((int) Math.round(fromFinal + (to - fromFinal) * ease));
            if (t >= 1 || !split.isDisplayable()) {
                timer.stop();
                if (!visible) split.getLeftComponent().setVisible(false);
                split.putClientProperty("modern.animation", null);
            }
        });
        split.putClientProperty("modern.animation", timer);
        timer.start();
    }

    /** Smoothly slides the right-hand inspector panel in or out with the same easing as the sidebar. */
    public static void setInspectorVisible(JSplitPane split, boolean visible) {
        Timer old = (Timer) split.getClientProperty("modern.inspectorAnimation");
        if (old != null) old.stop();

        int totalW = split.getWidth();
        if (visible) {
            split.getRightComponent().setVisible(true);
            split.setDividerSize(1);
        }

        int currentLoc = split.getDividerLocation();
        int from;
        if (visible) {
            from = (currentLoc > 0 && currentLoc < totalW) ? currentLoc : totalW;
        } else {
            from = (currentLoc > 0 && currentLoc < totalW) ? currentLoc : Math.max(0, totalW - scaled(260));
            int openW = totalW - from;
            if (openW > 20) split.putClientProperty("modern.inspectorWidth", openW);
        }

        Object saved = split.getClientProperty("modern.inspectorWidth");
        int desired = saved instanceof Integer ? Math.max((Integer) saved, scaled(260)) : scaled(260);
        int clampedWidth = Math.min(desired, Math.max(180, totalW - 160));
        int to = visible ? Math.max(160, totalW - clampedWidth) : totalW;

        if (REDUCE_MOTION || !split.isShowing() || totalW <= 0) {
            split.setDividerLocation(to);
            if (!visible) {
                split.getRightComponent().setVisible(false);
                split.setDividerSize(0);
            }
            split.revalidate();
            split.repaint();
            return;
        }
        final long start = System.nanoTime();
        final int fromFinal = from;
        final int toFinal = to;
        Timer timer = new Timer(1000 / 60, null);
        timer.addActionListener(e -> {
            double t = Math.min(1, (System.nanoTime() - start) / 220_000_000.0);
            double ease = 1 - Math.pow(1 - t, 3);
            split.setDividerLocation((int) Math.round(fromFinal + (toFinal - fromFinal) * ease));
            if (t >= 1 || !split.isDisplayable()) {
                timer.stop();
                if (!visible) {
                    split.getRightComponent().setVisible(false);
                    split.setDividerSize(0);
                }
                split.putClientProperty("modern.inspectorAnimation", null);
                split.revalidate();
                split.repaint();
            }
        });
        split.putClientProperty("modern.inspectorAnimation", timer);
        timer.start();
    }

    public static boolean isChinese() {
        try {
            de.neemann.gui.language.Language lang = de.neemann.digital.lang.Lang.currentLanguage();
            if (lang != null && lang.getName() != null) {
                return lang.getName().toLowerCase(Locale.ROOT).startsWith("zh");
            }
        } catch (Throwable ignored) { }
        return Locale.getDefault().getLanguage().equals("zh");
    }

    public static String words(String chinese, String english) {
        return isChinese() ? chinese : english;
    }

    /** A bounded hover transition. No timer runs while a control is idle. */
    private static final class MotionButtonUI extends BasicButtonUI {
        private Timer timer;
        private float amount;
        private javax.swing.event.ChangeListener listener;
        @Override public void installUI(JComponent c) {
            super.installUI(c);
            AbstractButton b = (AbstractButton) c;
            listener = e -> {
                float to = b.isEnabled() && (b.getModel().isRollover() || b.getModel().isPressed()) ? 1 : 0;
                if (timer != null) timer.stop();
                if (REDUCE_MOTION) { amount = to; b.repaint(); return; }
                float from = amount;
                long start = System.nanoTime();
                timer = new Timer(16, event -> {
                    float t = Math.min(1f, (System.nanoTime() - start) / 140_000_000f);
                    amount = from + (to - from) * (1 - (1 - t) * (1 - t));
                    b.repaint();
                    if (t == 1 || !b.isDisplayable()) ((Timer) event.getSource()).stop();
                });
                timer.start();
            };
            b.getModel().addChangeListener(listener);
        }
        @Override public void uninstallUI(JComponent c) {
            if (timer != null) timer.stop();
            ((AbstractButton) c).getModel().removeChangeListener(listener);
            super.uninstallUI(c);
        }
        @Override public void paint(Graphics graphics, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int inset = b.getModel().isPressed() ? 2 : 1;
            boolean primary = Boolean.TRUE.equals(b.getClientProperty("modern.primary"));
            boolean ghost = Boolean.TRUE.equals(b.getClientProperty("modern.ghost"));
            int arc = Math.min(12, Math.max(6, Math.min(c.getWidth(), c.getHeight()) - inset * 2));
            if (primary) {
                Color fill = primaryBackground();
                if (b.isEnabled() && amount > 0) fill = blend(fill, darkAppearance ? Color.WHITE : new Color(0x4A4C50), amount * .12f);
                g.setColor(b.isEnabled() ? fill : disabledPrimaryBackground());
                g.fillRoundRect(inset, inset, c.getWidth() - inset * 2, c.getHeight() - inset * 2, arc, arc);
            } else {
                Color overlay = darkAppearance ? Color.WHITE : new Color(34, 36, 40);
                int baseAlpha = ghost ? 0 : (darkAppearance ? 22 : 18);
                int hoverGain = ghost ? (b.getModel().isPressed() ? 38 : 24) : (b.getModel().isPressed() ? 28 : 16);
                int alpha;
                if (!b.isEnabled()) {
                    alpha = ghost ? 0 : (baseAlpha / 2);
                } else if (b.isSelected()) {
                    alpha = Math.max(baseAlpha, 36);
                } else {
                    alpha = baseAlpha + (int) (amount * hoverGain);
                }
                if (alpha > 0) {
                    g.setColor(new Color(overlay.getRed(), overlay.getGreen(), overlay.getBlue(), alpha));
                    g.fillRoundRect(inset, inset, c.getWidth() - inset * 2, c.getHeight() - inset * 2, arc, arc);
                }
            }
            if (b.hasFocus()) {
                g.setColor(new Color(0x4285E8));
                g.setStroke(new BasicStroke(2));
                g.drawRoundRect(2, 2, c.getWidth() - 5, c.getHeight() - 5, 12, 12);
            }
            g.dispose();
            super.paint(graphics, c);
        }
    }

    private static Color primaryBackground() {
        return darkAppearance ? new Color(0x0A84FF) : new Color(0x232427);
    }

    private static Color disabledPrimaryBackground() {
        return darkAppearance ? new Color(0x454548) : new Color(0xE4E5E7);
    }

    private static Color primaryText() {
        return Color.WHITE;
    }

    private static Color blend(Color from, Color to, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        return new Color(
                Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
                Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t));
    }
}

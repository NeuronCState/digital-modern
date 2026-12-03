/*
 * Copyright (c) 2017 Helmut Neemann
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.gui;

import javax.swing.*;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * File chooser that uses native OS file dialogs (NSOpenPanel/NSSavePanel on macOS,
 * native Windows file dialog on Windows) for standard single-file open/save flows,
 * and falls back to the scaled Swing JFileChooser for directory selection, multi-select,
 * custom accessories, or headless mode.
 */
public class MyFileChooser extends JFileChooser {

    private boolean nativeOverwriteConfirmed;

    /**
     * Create a new instance
     */
    public MyFileChooser() {
        super();
        matchScreenSize();
    }

    /**
     * Create a new instance
     *
     * @param folder the folder to use
     */
    public MyFileChooser(File folder) {
        super(folder);
        matchScreenSize();
    }

    private void matchScreenSize() {
        if (Screen.getInstance().getScaling() != 1)
            setPreferredSize(Screen.getInstance().scale(new Dimension(505, 326)));
    }

    /**
     * @return true if the last save dialog used a native OS save panel that already
     *         confirmed overwriting an existing file at the exact returned path.
     */
    public boolean isNativeOverwriteConfirmed() {
        return nativeOverwriteConfirmed;
    }

    @Override
    public int showOpenDialog(Component parent) throws HeadlessException {
        nativeOverwriteConfirmed = false;
        if (canUseNativeDialog())
            return showNativeDialog(parent, FileDialog.LOAD);
        return super.showOpenDialog(parent);
    }

    @Override
    public int showSaveDialog(Component parent) throws HeadlessException {
        nativeOverwriteConfirmed = false;
        if (canUseNativeDialog())
            return showNativeDialog(parent, FileDialog.SAVE);
        return super.showSaveDialog(parent);
    }

    private boolean canUseNativeDialog() {
        if (GraphicsEnvironment.isHeadless())
            return false;
        if (Boolean.getBoolean("digital.useSwingFileChooser"))
            return false;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("mac") && !os.contains("win"))
            return false;
        return getFileSelectionMode() == JFileChooser.FILES_ONLY
                && !isMultiSelectionEnabled()
                && getAccessory() == null;
    }

    private int showNativeDialog(Component parent, int mode) {
        Window owner = parent instanceof Window
                ? (Window) parent
                : (parent != null ? SwingUtilities.getWindowAncestor(parent) : null);

        String title = getDialogTitle();
        if (title == null || title.isEmpty()) {
            boolean zh = Locale.getDefault().getLanguage().equals("zh");
            title = mode == FileDialog.SAVE
                    ? (zh ? "保存" : "Save")
                    : (zh ? "打开" : "Open");
        }

        FileDialog fd;
        if (owner instanceof Frame)
            fd = new FileDialog((Frame) owner, title, mode);
        else if (owner instanceof Dialog)
            fd = new FileDialog((Dialog) owner, title, mode);
        else
            fd = new FileDialog((Frame) null, title, mode);

        File selected = getSelectedFile();
        File dir = getCurrentDirectory();
        if (selected != null && selected.getParentFile() != null && selected.getParentFile().isDirectory())
            dir = selected.getParentFile();
        if (dir != null && dir.isDirectory())
            fd.setDirectory(dir.getAbsolutePath());

        if (mode == FileDialog.SAVE && selected != null)
            fd.setFile(selected.getName());

        Set<String> allowedExts = collectAllowedExtensions();
        if (mode == FileDialog.LOAD && !allowedExts.isEmpty()) {
            fd.setFilenameFilter((d, name) -> {
                if (name == null) return false;
                String lower = name.toLowerCase(Locale.ROOT);
                for (String ext : allowedExts) {
                    if (lower.endsWith("." + ext))
                        return true;
                }
                return false;
            });
        }

        fd.setVisible(true);
        String chosenFile = fd.getFile();
        String chosenDir = fd.getDirectory();
        fd.dispose();

        if (chosenFile == null || chosenDir == null)
            return JFileChooser.CANCEL_OPTION;

        File result = new File(chosenDir, chosenFile);
        setCurrentDirectory(new File(chosenDir));
        setSelectedFile(result);
        nativeOverwriteConfirmed = (mode == FileDialog.SAVE && result.exists());
        return JFileChooser.APPROVE_OPTION;
    }

    private Set<String> collectAllowedExtensions() {
        Set<String> exts = new LinkedHashSet<>();
        FileFilter active = getFileFilter();
        if (active instanceof FileNameExtensionFilter) {
            for (String e : ((FileNameExtensionFilter) active).getExtensions())
                exts.add(e.toLowerCase(Locale.ROOT));
        }
        for (FileFilter f : getChoosableFileFilters()) {
            if (f instanceof FileNameExtensionFilter) {
                for (String e : ((FileNameExtensionFilter) f).getExtensions())
                    exts.add(e.toLowerCase(Locale.ROOT));
            }
        }
        return exts;
    }
}

/*
 * Copyright (c) 2026 晨光
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.modern;

import de.neemann.digital.draw.elements.Circuit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Session & crash-recovery auto-save manager.
 *
 * <p>Stores unsaved circuit snapshots under {@code ~/Documents/Digital/autosave/}
 * (falling back to {@code java.io.tmpdir/digital_autosave} in headless/sandboxed
 * environments). Snapshots are kept when closing without saving so reopening
 * Digital automatically restores the previous unsaved session, and cleared once
 * the user explicitly saves the circuit.</p>
 */
public final class AutoSaveManager {
    public static File resolveAutosaveDir() {
        String prop = System.getProperty("digital.autosaveDir");
        if (prop != null && !prop.isEmpty()) {
            File custom = new File(prop);
            if (custom.isDirectory() || custom.mkdirs()) return custom;
        }
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.isEmpty()) {
            File docsDigital = new File(new File(new File(userHome, "Documents"), "Digital"), "autosave");
            if (docsDigital.isDirectory() || docsDigital.mkdirs()) return docsDigital;
        }
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "digital_autosave");
        tmpDir.mkdirs();
        return tmpDir;
    }

    private final File draftFile;
    private final File metaFile;

    public AutoSaveManager() {
        File dir = resolveAutosaveDir();
        String sessionId = UUID.randomUUID().toString().substring(0, 8);
        this.draftFile = new File(dir, "draft_" + sessionId + ".dig");
        this.metaFile = new File(dir, "draft_" + sessionId + ".meta");
    }

    /** Reuses an existing recovery entry so restored tabs update/clear the same draft files. */
    public AutoSaveManager(RecoveryEntry entry) {
        this.draftFile = entry.draftFile;
        this.metaFile = entry.metaFile;
    }

    /**
     * Saves a recovery snapshot of the given circuit.
     */
    public void saveDraft(Circuit circuit, File originalFile) {
        if (circuit == null) return;
        try {
            File dir = draftFile.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) return;
            circuit.save(draftFile);
            String origin = originalFile != null ? originalFile.getAbsolutePath() : "";
            Files.writeString(metaFile.toPath(), origin, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // Auto-save is best-effort and must never interrupt editing.
        }
    }

    /**
     * Removes the recovery snapshot for this tab (called on explicit save or clean close).
     */
    public void clearDraft() {
        if (draftFile.exists()) draftFile.delete();
        if (metaFile.exists()) metaFile.delete();
    }

    /**
     * Represents an unsaved session draft discovered at startup.
     */
    public static final class RecoveryEntry {
        public final File draftFile;
        public final File metaFile;
        public final File originalFile;

        RecoveryEntry(File draftFile, File metaFile, File originalFile) {
            this.draftFile = draftFile;
            this.metaFile = metaFile;
            this.originalFile = originalFile;
        }

        public String getDisplayName() {
            if (originalFile != null) return originalFile.getName();
            return ModernUI.words("未命名电路", "Untitled circuit");
        }

        public void delete() {
            if (draftFile.exists()) draftFile.delete();
            if (metaFile.exists()) metaFile.delete();
        }
    }

    /**
     * Scans the autosave directory for unsaved session drafts left from the previous session.
     */
    public static List<RecoveryEntry> findRecoveryDrafts() {
        List<RecoveryEntry> result = new ArrayList<>();
        File dir = resolveAutosaveDir();
        if (!dir.isDirectory()) return result;
        File[] files = dir.listFiles((d, name) -> name.startsWith("draft_") && name.endsWith(".dig"));
        if (files == null) return result;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (f.length() == 0) {
                f.delete();
                continue;
            }
            String metaName = f.getName().replace(".dig", ".meta");
            File meta = new File(dir, metaName);
            File origin = null;
            if (meta.exists()) {
                try {
                    String path = Files.readString(meta.toPath(), StandardCharsets.UTF_8).trim();
                    if (!path.isEmpty()) origin = new File(path);
                } catch (IOException ignored) {
                }
            }
            result.add(new RecoveryEntry(f, meta, origin));
        }
        return result;
    }
}

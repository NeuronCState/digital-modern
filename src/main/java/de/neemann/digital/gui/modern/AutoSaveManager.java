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
import java.util.List;
import java.util.UUID;

/**
 * Lightweight crash-recovery auto-save manager.
 * Periodically snapshots unsaved circuits to ~/.digital_autosave/ and clears
 * them on clean save or normal window close.
 */
public final class AutoSaveManager {
    private static File resolveAutosaveDir() {
        String prop = System.getProperty("digital.autosaveDir");
        if (prop != null && !prop.isEmpty()) {
            File custom = new File(prop);
            if (custom.isDirectory() || custom.mkdirs()) return custom;
        }
        File homeDir = new File(System.getProperty("user.home"), ".digital_autosave");
        if (homeDir.isDirectory() || homeDir.mkdirs()) return homeDir;
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "digital_autosave");
        tmpDir.mkdirs();
        return tmpDir;
    }

    private final String sessionId;
    private final File draftFile;
    private final File metaFile;

    public AutoSaveManager() {
        File dir = resolveAutosaveDir();
        this.sessionId = UUID.randomUUID().toString().substring(0, 8);
        this.draftFile = new File(dir, "draft_" + sessionId + ".dig");
        this.metaFile = new File(dir, "draft_" + sessionId + ".meta");
    }

    /**
     * Saves a recovery snapshot of the given circuit if modified.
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
     * Removes the recovery snapshot for this session (called on explicit save or clean close).
     */
    public void clearDraft() {
        if (draftFile.exists()) draftFile.delete();
        if (metaFile.exists()) metaFile.delete();
    }

    /**
     * Represents a leftover crash-recovery draft discovered at startup.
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
     * Scans ~/.digital_autosave/ for recovery drafts left behind by an abnormal exit.
     */
    public static List<RecoveryEntry> findRecoveryDrafts() {
        List<RecoveryEntry> result = new ArrayList<>();
        File dir = resolveAutosaveDir();
        if (!dir.isDirectory()) return result;
        File[] files = dir.listFiles((d, name) -> name.startsWith("draft_") && name.endsWith(".dig"));
        if (files == null) return result;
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

/*
 * Copyright (c) 2018 Helmut Neemann
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.release;

import de.neemann.digital.gui.modern.ModernUI;
import de.neemann.gui.InfoDialog;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.net.URI;
import java.util.prefs.Preferences;

/**
 * Checks Digital Modern GitHub Releases for updates and supports
 * one-click in-place folder overwrite upgrades.
 */
public final class CheckForNewRelease {

    private static final long ADAY = 24L * 60 * 60 * 1000;
    private static final String PREF_LAST = "last_modern";
    private static final String PREF_ASKED = "asked_modern";
    private static final Preferences PREFS = Preferences.userRoot().node("dig").node("rev");

    private CheckForNewRelease() {
    }

    /**
     * Automatically checks for a new Digital Modern release at most once per day
     * and prompts the user with an in-place update dialog if a newer version exists.
     *
     * @param parent the parent window
     */
    public static void showReleaseDialog(Window parent) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        long lastAsked = PREFS.getLong(PREF_LAST, -1);
        long now = System.currentTimeMillis();
        if (now - lastAsked < ADAY) {
            return;
        }
        PREFS.putLong(PREF_LAST, now);

        Thread thread = new Thread(() -> {
            String runningRev = InfoDialog.getInstance().getRevision();
            if (runningRev == null || runningRev.equals(InfoDialog.UNKNOWN)) {
                return;
            }
            try {
                ReleaseInfo info = new ReleaseInfo();
                String latestRev = info.getVersion();
                if (latestRev == null || latestRev.isEmpty()) {
                    return;
                }
                if (ReleaseInfo.compareVersions(runningRev, latestRev) >= 0) {
                    return;
                }
                String asked = PREFS.get(PREF_ASKED, "none");
                if (asked.equals(latestRev)) {
                    return;
                }
                PREFS.put(PREF_ASKED, latestRev);
                SwingUtilities.invokeLater(() -> showUpdatePrompt(parent, runningRev, info));
            } catch (IOException ignored) {
                // Silent on background startup check
            }
        }, "digital-modern-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Manually checks for updates immediately (triggered from the Help menu).
     *
     * @param parent the parent window
     */
    public static void checkNow(Window parent) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        String runningRev = InfoDialog.getInstance().getRevision();
        Thread thread = new Thread(() -> {
            try {
                ReleaseInfo info = new ReleaseInfo();
                String latestRev = info.getVersion();
                if (latestRev == null || latestRev.isEmpty()) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                            parent,
                            ModernUI.words("未找到可用的发布版本。", "No published release found."),
                            ModernUI.words("检查更新", "Check for Updates"),
                            JOptionPane.INFORMATION_MESSAGE));
                    return;
                }
                boolean isUpToDate = runningRev != null
                        && !runningRev.equals(InfoDialog.UNKNOWN)
                        && ReleaseInfo.compareVersions(runningRev, latestRev) >= 0;
                SwingUtilities.invokeLater(() -> {
                    if (isUpToDate) {
                        int choice = JOptionPane.showOptionDialog(
                                parent,
                                ModernUI.words(
                                        "当前已是最新版本 (" + runningRev + ")。\n更新源：" + ReleaseInfo.REPO_OWNER + "/" + ReleaseInfo.REPO_NAME,
                                        "You are already on the latest version (" + runningRev + ").\nSource: " + ReleaseInfo.REPO_OWNER + "/" + ReleaseInfo.REPO_NAME),
                                ModernUI.words("检查更新", "Check for Updates"),
                                JOptionPane.YES_NO_OPTION,
                                JOptionPane.INFORMATION_MESSAGE,
                                null,
                                new Object[]{
                                        ModernUI.words("确定", "OK"),
                                        ModernUI.words("重新下载并覆盖", "Reinstall / Overwrite")
                                },
                                ModernUI.words("确定", "OK"));
                        if (choice == 1) {
                            showUpdatePrompt(parent, runningRev, info);
                        }
                    } else {
                        showUpdatePrompt(parent, runningRev, info);
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                        parent,
                        ModernUI.words(
                                "无法连接到 GitHub Release：\n" + ex.getMessage(),
                                "Failed to check GitHub Releases:\n" + ex.getMessage()),
                        ModernUI.words("检查更新失败", "Update Check Failed"),
                        JOptionPane.ERROR_MESSAGE));
            }
        }, "digital-modern-manual-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static void showUpdatePrompt(Window parent, String runningRev, ReleaseInfo info) {
        SelfUpdater.InstallTarget target = SelfUpdater.detectInstallTarget();
        ReleaseInfo.Asset asset = info.selectAsset(target.getKind());

        String curVer = (runningRev == null || runningRev.equals(InfoDialog.UNKNOWN))
                ? ModernUI.words("开发版 / 本地构建", "Dev / Local build")
                : runningRev;

        StringBuilder msg = new StringBuilder();
        msg.append(ModernUI.words("发现新版本：", "New version available: "))
                .append(info.getVersion()).append("\n")
                .append(ModernUI.words("当前版本：", "Current version: "))
                .append(curVer).append("\n")
                .append(ModernUI.words("更新源：", "Source: "))
                .append(ReleaseInfo.REPO_OWNER).append("/").append(ReleaseInfo.REPO_NAME).append("\n")
                .append(ModernUI.words("覆盖目标目录：", "Target folder: "))
                .append(target.getTargetDir().getAbsolutePath()).append("\n");

        if (asset != null) {
            msg.append(ModernUI.words("匹配安装包：", "Matched package: "))
                    .append(asset.getName());
            if (asset.getSize() > 0) {
                msg.append(String.format(" (%.1f MB)", asset.getSize() / (1024.0 * 1024.0)));
            }
            msg.append("\n");
        }

        String notes = info.getReleaseNotes();
        if (notes != null && !notes.isEmpty()) {
            String trimmed = notes.length() > 600 ? notes.substring(0, 600) + "…" : notes;
            msg.append("\n").append(trimmed);
        }

        JTextArea area = new JTextArea(msg.toString());
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(ModernUI.scaled(480), ModernUI.scaled(240)));
        scroll.setBorder(BorderFactory.createEmptyBorder());

        String btnUpdate = ModernUI.words("下载并覆盖更新", "Download & Overwrite");
        String btnBrowser = ModernUI.words("打开发布页", "Open Releases Page");
        String btnLater = ModernUI.words("稍后", "Later");

        Object[] options = asset != null
                ? new Object[]{btnUpdate, btnBrowser, btnLater}
                : new Object[]{btnBrowser, btnLater};

        int res = JOptionPane.showOptionDialog(
                parent,
                scroll,
                ModernUI.words("Digital Modern 更新", "Digital Modern Update"),
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE,
                null,
                options,
                options[0]);

        if (asset != null && res == 0) {
            startInPlaceUpdate(parent, asset, target);
        } else if ((asset != null && res == 1) || (asset == null && res == 0)) {
            openReleasePage(info.getUrl());
        }
    }

    private static void startInPlaceUpdate(Window parent, ReleaseInfo.Asset asset,
                                           SelfUpdater.InstallTarget target) {
        JDialog progressDialog = new JDialog(
                parent,
                ModernUI.words("正在更新 Digital Modern…", "Updating Digital Modern…"),
                Dialog.ModalityType.MODELESS);
        progressDialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        JLabel statusLabel = new JLabel(ModernUI.words(
                "正在下载 " + asset.getName() + "…",
                "Downloading " + asset.getName() + "…"));
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setStringPainted(true);
        bar.setIndeterminate(asset.getSize() <= 0);

        JPanel panel = new JPanel(new BorderLayout(0, ModernUI.scaled(10)));
        panel.setBorder(BorderFactory.createEmptyBorder(
                ModernUI.scaled(16), ModernUI.scaled(20), ModernUI.scaled(16), ModernUI.scaled(20)));
        panel.add(statusLabel, BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        progressDialog.getContentPane().add(panel);
        progressDialog.setSize(ModernUI.scaled(420), ModernUI.scaled(125));
        progressDialog.setLocationRelativeTo(parent);
        progressDialog.setVisible(true);

        Thread worker = new Thread(() -> {
            try {
                SelfUpdater.downloadAndApplyUpdate(asset, target, (done, total, customText) ->
                        SwingUtilities.invokeLater(() -> {
                            if (customText != null) {
                                statusLabel.setText(customText);
                                bar.setIndeterminate(true);
                            } else if (total > 0) {
                                bar.setIndeterminate(false);
                                int pct = (int) Math.min(100, (done * 100L) / total);
                                bar.setValue(pct);
                                statusLabel.setText(String.format(
                                        ModernUI.words("正在下载 %s (%.1f / %.1f MB)…", "Downloading %s (%.1f / %.1f MB)…"),
                                        asset.getName(),
                                        done / (1024.0 * 1024.0),
                                        total / (1024.0 * 1024.0)));
                            }
                        }));
                SwingUtilities.invokeLater(() -> {
                    progressDialog.dispose();
                    System.exit(0);
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    progressDialog.dispose();
                    JOptionPane.showMessageDialog(
                            parent,
                            ModernUI.words(
                                    "更新失败：" + ex.getMessage() + "\n请检查网络或目录写入权限。",
                                    "Update failed: " + ex.getMessage() + "\nPlease check network or folder write permissions."),
                            ModernUI.words("更新失败", "Update Failed"),
                            JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "digital-modern-update-download");
        worker.setDaemon(true);
        worker.start();
    }

    private static void openReleasePage(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url != null && !url.isEmpty() ? url : ReleaseInfo.RELEASE_PAGE_URL));
            }
        } catch (Exception ignored) {
        }
    }

}

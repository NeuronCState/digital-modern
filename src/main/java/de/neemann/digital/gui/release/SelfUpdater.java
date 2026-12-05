/*
 * Copyright (c) 2026 digital-modern contributors
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.release;

import de.neemann.digital.gui.Main;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Downloads a Digital Modern GitHub Release package and overwrites the current
 * application directory in-place before relaunching the updated app.
 */
public final class SelfUpdater {

    /**
     * Detected installation layout of the currently running application.
     */
    public enum InstallKind {
        /** macOS Digital.app bundle (overwritten from .dmg via ditto). */
        MAC_APP_BUNDLE,
        /** Windows jpackage folder containing Digital.exe (overwritten from .zip). */
        WINDOWS_APP_DIR,
        /** Linux self-contained folder containing Digital.sh / runtime (overwritten from .zip). */
        LINUX_APP_DIR,
        /** Portable JAR folder containing Digital.jar (overwritten from portable .zip or .jar). */
        PORTABLE_JAR_DIR
    }

    /**
     * Describes where the currently running app is installed and how to overwrite it.
     */
    public static final class InstallTarget {
        private final InstallKind kind;
        private final File targetDir;
        private final File launchFile;

        /**
         * Creates an installation target descriptor.
         *
         * @param kind       installation layout
         * @param targetDir  folder to overwrite (e.g. Digital.app or Digital/)
         * @param launchFile executable or jar to relaunch after update
         */
        public InstallTarget(InstallKind kind, File targetDir, File launchFile) {
            this.kind = kind;
            this.targetDir = targetDir;
            this.launchFile = launchFile;
        }

        /**
         * @return installation layout kind
         */
        public InstallKind getKind() {
            return kind;
        }

        /**
         * @return directory that will be overwritten
         */
        public File getTargetDir() {
            return targetDir;
        }

        /**
         * @return file to relaunch after update
         */
        public File getLaunchFile() {
            return launchFile;
        }
    }

    /**
     * Progress callback for downloads and extraction.
     */
    public interface ProgressListener {
        /**
         * Called periodically during download/preparation.
         *
         * @param bytesDone  downloaded bytes
         * @param totalBytes total bytes (-1 if unknown)
         * @param statusText human-readable status message
         */
        void onProgress(long bytesDone, long totalBytes, String statusText);
    }

    private SelfUpdater() {
    }

    /**
     * Detects the current installation directory and packaging kind.
     *
     * @return detected installation target
     */
    public static InstallTarget detectInstallTarget() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        File codeFile = resolveCodeSourceFile();
        File baseDir = (codeFile != null && codeFile.isFile())
                ? codeFile.getParentFile()
                : (codeFile != null ? codeFile : new File(System.getProperty("user.dir", ".")));

        // 1. macOS .app bundle (e.g., /Applications/Digital.app/Contents/app/Digital.jar)
        if (os.contains("mac")) {
            File cur = baseDir;
            while (cur != null) {
                if (cur.getName().endsWith(".app") && new File(cur, "Contents").isDirectory()) {
                    return new InstallTarget(InstallKind.MAC_APP_BUNDLE, cur, cur);
                }
                cur = cur.getParentFile();
            }
        }

        // 2. Windows jpackage app-image (e.g., C:\Tools\Digital\app\Digital.jar + Digital.exe)
        if (os.contains("win")) {
            File parent = baseDir != null ? baseDir.getParentFile() : null;
            if (parent != null && new File(parent, "Digital.exe").isFile()) {
                return new InstallTarget(InstallKind.WINDOWS_APP_DIR, parent, new File(parent, "Digital.exe"));
            }
            if (baseDir != null && new File(baseDir, "Digital.exe").isFile()) {
                return new InstallTarget(InstallKind.WINDOWS_APP_DIR, baseDir, new File(baseDir, "Digital.exe"));
            }
        }

        // 3. Linux self-contained folder (Digital.sh + runtime/)
        if (os.contains("nux") || os.contains("nix")) {
            if (baseDir != null && new File(baseDir, "Digital.sh").isFile()) {
                return new InstallTarget(InstallKind.LINUX_APP_DIR, baseDir, new File(baseDir, "Digital.sh"));
            }
        }

        // 4. Fallback: portable JAR directory
        File jarFile = (codeFile != null && codeFile.isFile() && codeFile.getName().endsWith(".jar"))
                ? codeFile
                : new File(baseDir, "Digital.jar");
        return new InstallTarget(InstallKind.PORTABLE_JAR_DIR, baseDir, jarFile);
    }

    private static File resolveCodeSourceFile() {
        try {
            URL loc = Main.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc != null) {
                return new File(loc.toURI()).getAbsoluteFile();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Downloads the release asset and spawns a detached helper script that waits
     * for this JVM to exit, directly overwrites {@code target.getTargetDir()},
     * and relaunches the updated application.
     *
     * @param asset    release asset to download
     * @param target   current installation target
     * @param listener optional progress callback
     * @throws IOException if download, extraction, or script launch fails
     */
    public static void downloadAndApplyUpdate(ReleaseInfo.Asset asset,
                                              InstallTarget target,
                                              ProgressListener listener) throws IOException {
        Path workDir = Files.createTempDirectory("digital-modern-update-");
        File downloaded = new File(workDir.toFile(), asset.getName());
        downloadFile(asset.getDownloadUrl(), downloaded, asset.getSize(), listener);

        long pid = ProcessHandle.current().pid();
        String lowerName = asset.getName().toLowerCase(Locale.ROOT);

        if (target.getKind() == InstallKind.MAC_APP_BUNDLE && lowerName.endsWith(".dmg")) {
            applyMacDmgUpdate(workDir, downloaded, target, pid, listener);
            return;
        }

        File sourceDir;
        if (lowerName.endsWith(".zip")) {
            if (listener != null) {
                listener.onProgress(asset.getSize(), asset.getSize(), "正在解压更新包… / Extracting…");
            }
            File extractedRoot = new File(workDir.toFile(), "extracted");
            unzip(downloaded, extractedRoot);
            sourceDir = unwrapSingleChildDir(extractedRoot);
        } else if (lowerName.endsWith(".jar")) {
            File stageDir = new File(workDir.toFile(), "stage");
            if (!stageDir.mkdirs() && !stageDir.isDirectory()) {
                throw new IOException("Cannot create stage directory: " + stageDir);
            }
            Files.copy(downloaded.toPath(), new File(stageDir, target.getLaunchFile().getName()).toPath());
            sourceDir = stageDir;
        } else {
            throw new IOException("Unsupported update package format: " + asset.getName());
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            launchWindowsOverwriteScript(workDir, sourceDir, target, pid);
        } else {
            launchUnixOverwriteScript(workDir, sourceDir, target, pid);
        }
    }

    private static void downloadFile(String urlStr, File dest, long expectedSize,
                                     ProgressListener listener) throws IOException {
        HttpURLConnection conn = openWithRedirects(urlStr, 6);
        try {
            long total = conn.getContentLengthLong();
            if (total <= 0) total = expectedSize;
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[32 * 1024];
                long done = 0;
                int n;
                long lastNotify = 0;
                while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (listener != null && (now - lastNotify >= 100 || done == total)) {
                        lastNotify = now;
                        listener.onProgress(done, total, null);
                    }
                }
            }
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, int maxRedirects) throws IOException {
        String current = urlStr;
        for (int i = 0; i <= maxRedirects; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(60_000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Digital-Modern-Updater");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("Redirect without Location header");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new IOException("Download failed with HTTP " + code);
            }
            return conn;
        }
        throw new IOException("Too many HTTP redirects while downloading update");
    }

    private static void unzip(File zipFile, File destDir) throws IOException {
        Path destRoot = destDir.toPath().toAbsolutePath().normalize();
        Files.createDirectories(destRoot);
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zipFile.toPath())))) {
            ZipEntry entry;
            byte[] buf = new byte[32 * 1024];
            while ((entry = zis.getNextEntry()) != null) {
                Path target = destRoot.resolve(entry.getName()).normalize();
                if (!target.startsWith(destRoot)) {
                    throw new IOException("Blocked Zip Slip entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    try (FileOutputStream fos = new FileOutputStream(target.toFile())) {
                        int n;
                        while ((n = zis.read(buf)) >= 0) {
                            fos.write(buf, 0, n);
                        }
                    }
                }
                zis.closeEntry();
            }
        }
    }

    private static File unwrapSingleChildDir(File extractedRoot) {
        File[] children = extractedRoot.listFiles(f -> !f.getName().startsWith(".") && !f.getName().equals("__MACOSX"));
        if (children != null && children.length == 1 && children[0].isDirectory()) {
            return children[0];
        }
        return extractedRoot;
    }

    private static void applyMacDmgUpdate(Path workDir, File dmgFile, InstallTarget target,
                                          long pid, ProgressListener listener) throws IOException {
        if (listener != null) {
            listener.onProgress(1, 1, "正在准备覆盖 Digital.app… / Preparing Digital.app update…");
        }
        File mountDir = new File(workDir.toFile(), "mnt");
        if (!mountDir.mkdirs() && !mountDir.isDirectory()) {
            throw new IOException("Cannot create mount directory: " + mountDir);
        }
        File script = new File(workDir.toFile(), "apply_update.sh");
        String targetPath = target.getTargetDir().getAbsolutePath();
        String dmgPath = dmgFile.getAbsolutePath();
        String mntPath = mountDir.getAbsolutePath();
        String workPath = workDir.toAbsolutePath().toString();

        String sh = "#!/bin/sh\n"
                + "set -e\n"
                + "PID=" + pid + "\n"
                + "while kill -0 \"$PID\" 2>/dev/null; do sleep 0.3; done\n"
                + "hdiutil attach -nobrowse -readonly -mountpoint " + shQuote(mntPath) + " " + shQuote(dmgPath) + " >/dev/null\n"
                + "SRC_APP=" + shQuote(mntPath + "/Digital.app") + "\n"
                + "if [ ! -d \"$SRC_APP\" ]; then\n"
                + "  SRC_APP=$(find " + shQuote(mntPath) + " -maxdepth 2 -name '*.app' | head -n 1)\n"
                + "fi\n"
                + "if [ -d \"$SRC_APP\" ]; then\n"
                + "  ditto \"$SRC_APP\" " + shQuote(targetPath) + "\n"
                + "  xattr -dr com.apple.quarantine " + shQuote(targetPath) + " 2>/dev/null || true\n"
                + "fi\n"
                + "hdiutil detach " + shQuote(mntPath) + " -force >/dev/null 2>&1 || true\n"
                + "open -n " + shQuote(targetPath) + " || true\n"
                + "rm -rf " + shQuote(workPath) + " >/dev/null 2>&1 || true\n";

        Files.writeString(script.toPath(), sh, StandardCharsets.UTF_8);
        script.setExecutable(true);
        new ProcessBuilder("/bin/sh", script.getAbsolutePath())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    private static void launchWindowsOverwriteScript(Path workDir, File sourceDir,
                                                     InstallTarget target, long pid) throws IOException {
        File script = new File(workDir.toFile(), "apply_update.bat");
        String src = sourceDir.getAbsolutePath();
        String dst = target.getTargetDir().getAbsolutePath();
        String work = workDir.toAbsolutePath().toString();
        String relaunchCmd;
        if (target.getKind() == InstallKind.WINDOWS_APP_DIR) {
            relaunchCmd = "start \"\" \"" + target.getLaunchFile().getAbsolutePath() + "\"";
        } else {
            String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "javaw.exe").getAbsolutePath();
            relaunchCmd = "start \"\" \"" + javaBin + "\" -jar \"" + target.getLaunchFile().getAbsolutePath() + "\"";
        }

        String bat = "@echo off\r\n"
                + "setlocal\r\n"
                + ":waitloop\r\n"
                + "tasklist /FI \"PID eq " + pid + "\" 2>NUL | find /I \"" + pid + "\" >NUL\r\n"
                + "if not errorlevel 1 (\r\n"
                + "  timeout /t 1 /nobreak >NUL\r\n"
                + "  goto waitloop\r\n"
                + ")\r\n"
                + "robocopy \"" + src + "\" \"" + dst + "\" /E /IS /IT /R:5 /W:1 >NUL\r\n"
                + "if errorlevel 8 (\r\n"
                + "  xcopy \"" + src + "\\*\" \"" + dst + "\\\" /E /Y /I /Q >NUL\r\n"
                + ")\r\n"
                + relaunchCmd + "\r\n"
                + "rmdir /S /Q \"" + work + "\" >NUL 2>&1\r\n";

        Files.writeString(script.toPath(), bat, StandardCharsets.UTF_8);
        List<String> cmd = new ArrayList<>();
        cmd.add("cmd.exe");
        cmd.add("/c");
        cmd.add("start");
        cmd.add("\"\"");
        cmd.add("/min");
        cmd.add(script.getAbsolutePath());
        new ProcessBuilder(cmd)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    private static void launchUnixOverwriteScript(Path workDir, File sourceDir,
                                                  InstallTarget target, long pid) throws IOException {
        File script = new File(workDir.toFile(), "apply_update.sh");
        String src = sourceDir.getAbsolutePath();
        String dst = target.getTargetDir().getAbsolutePath();
        String work = workDir.toAbsolutePath().toString();
        String relaunchCmd;
        if (target.getKind() == InstallKind.LINUX_APP_DIR) {
            String shLauncher = target.getLaunchFile().getAbsolutePath();
            relaunchCmd = "chmod +x " + shQuote(shLauncher) + " 2>/dev/null || true\n"
                    + "nohup " + shQuote(shLauncher) + " >/dev/null 2>&1 &\n";
        } else {
            String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath();
            relaunchCmd = "nohup " + shQuote(javaBin) + " -jar " + shQuote(target.getLaunchFile().getAbsolutePath()) + " >/dev/null 2>&1 &\n";
        }

        String sh = "#!/bin/sh\n"
                + "set -e\n"
                + "PID=" + pid + "\n"
                + "while kill -0 \"$PID\" 2>/dev/null; do sleep 0.3; done\n"
                + "cp -Rf " + shQuote(src) + "/. " + shQuote(dst) + "/\n"
                + relaunchCmd
                + "rm -rf " + shQuote(work) + " >/dev/null 2>&1 || true\n";

        Files.writeString(script.toPath(), sh, StandardCharsets.UTF_8);
        script.setExecutable(true);
        new ProcessBuilder("/bin/sh", script.getAbsolutePath())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    private static String shQuote(String s) {
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }
}

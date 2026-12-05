/*
 * Copyright (c) 2018 Helmut Neemann / 2026 digital-modern contributors
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.release;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Fetches latest release metadata and downloadable assets from the
 * Digital Modern GitHub Releases API.
 */
public final class ReleaseInfo {
    /** GitHub repository owner for Digital Modern. */
    public static final String REPO_OWNER = "NeuronCState";
    /** GitHub repository name for Digital Modern. */
    public static final String REPO_NAME = "digital-modern";
    /** GitHub Releases API endpoint for Digital Modern. */
    public static final String RELEASE_API_URL =
            "https://api.github.com/repos/" + REPO_OWNER + "/" + REPO_NAME + "/releases/latest";
    /** GitHub Releases web page for Digital Modern. */
    public static final String RELEASE_PAGE_URL =
            "https://github.com/" + REPO_OWNER + "/" + REPO_NAME + "/releases/latest";

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    /**
     * Represents a single downloadable release asset.
     */
    public static final class Asset {
        private final String name;
        private final String downloadUrl;
        private final long size;

        /**
         * Creates a release asset descriptor.
         *
         * @param name        asset filename
         * @param downloadUrl browser_download_url
         * @param size        file size in bytes
         */
        public Asset(String name, String downloadUrl, long size) {
            this.name = name;
            this.downloadUrl = downloadUrl;
            this.size = size;
        }

        /**
         * @return asset filename
         */
        public String getName() {
            return name;
        }

        /**
         * @return direct download URL
         */
        public String getDownloadUrl() {
            return downloadUrl;
        }

        /**
         * @return file size in bytes
         */
        public long getSize() {
            return size;
        }
    }

    private final String version;
    private final String url;
    private final String releaseNotes;
    private final List<Asset> assets;

    /**
     * Fetches the latest release info from {@link #RELEASE_API_URL}.
     *
     * @throws IOException if the network request or JSON parsing fails
     */
    public ReleaseInfo() throws IOException {
        this(RELEASE_API_URL);
    }

    ReleaseInfo(String releaseUrl) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(releaseUrl).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Digital-Modern-Updater");
        conn.setInstanceFollowRedirects(true);

        int status = conn.getResponseCode();
        if (status < 200 || status >= 300) {
            throw new IOException("GitHub API HTTP " + status + " for " + releaseUrl);
        }

        try (InputStream in = conn.getInputStream()) {
            JSONTokener tok = new JSONTokener(in);
            JSONObject obj = new JSONObject(tok);

            this.version = obj.optString("tag_name", "").trim();
            this.url = obj.optString("html_url", RELEASE_PAGE_URL).trim();
            this.releaseNotes = obj.optString("body", "").trim();

            List<Asset> parsed = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("assets");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject a = arr.optJSONObject(i);
                    if (a == null) continue;
                    String name = a.optString("name", "");
                    String dl = a.optString("browser_download_url", "");
                    long size = a.optLong("size", -1L);
                    if (!name.isEmpty() && !dl.isEmpty()) {
                        parsed.add(new Asset(name, dl, size));
                    }
                }
            }
            this.assets = Collections.unmodifiableList(parsed);
        } catch (JSONException e) {
            throw new IOException("Invalid GitHub release JSON", e);
        } finally {
            conn.disconnect();
        }
    }

    /**
     * @return the latest release tag name (e.g. "v1.0.0")
     */
    public String getVersion() {
        return version;
    }

    /**
     * @return the release web page URL
     */
    public String getUrl() {
        return url;
    }

    /**
     * @return markdown release notes body
     */
    public String getReleaseNotes() {
        return releaseNotes;
    }

    /**
     * @return list of downloadable release assets
     */
    public List<Asset> getAssets() {
        return assets;
    }

    /**
     * Selects the best matching release asset for the given installation kind.
     *
     * @param kind detected installation layout
     * @return matching asset or null if none found
     */
    public Asset selectAsset(SelfUpdater.InstallKind kind) {
        switch (kind) {
            case MAC_APP_BUNDLE:
                Asset dmg = findAsset(".dmg", "macos");
                if (dmg != null) return dmg;
                return findAsset(".dmg", null);
            case WINDOWS_APP_DIR:
                Asset win = findAsset(".zip", "windows");
                if (win != null) return win;
                return findAsset(".zip", "win");
            case LINUX_APP_DIR:
                Asset linux = findAsset(".zip", "linux");
                if (linux != null) return linux;
                return findAsset(".zip", "portable");
            case PORTABLE_JAR_DIR:
            default:
                Asset portable = findAsset(".zip", "portable");
                if (portable != null) return portable;
                return findAsset(".jar", null);
        }
    }

    private Asset findAsset(String suffix, String keyword) {
        String suf = suffix.toLowerCase(Locale.ROOT);
        String kw = keyword != null ? keyword.toLowerCase(Locale.ROOT) : null;
        for (Asset a : assets) {
            String n = a.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(suf) && (kw == null || n.contains(kw))) {
                return a;
            }
        }
        return null;
    }

    /**
     * Compares two version tags (e.g. "v1.0.0" vs "v1.0.1").
     *
     * @param current current running version
     * @param latest  latest release version
     * @return negative if current &lt; latest, 0 if equal, positive if current &gt; latest
     */
    public static int compareVersions(String current, String latest) {
        int[] a = parseVersionParts(current);
        int[] b = parseVersionParts(latest);
        if (a == null || b == null) {
            String ca = normalizeTag(current);
            String cb = normalizeTag(latest);
            return ca.equals(cb) ? 0 : -1;
        }
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int va = i < a.length ? a[i] : 0;
            int vb = i < b.length ? b[i] : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static String normalizeTag(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }
        return t;
    }

    private static int[] parseVersionParts(String raw) {
        String s = normalizeTag(raw);
        if (s.isEmpty()) return null;
        int dash = s.indexOf('-');
        if (dash > 0) {
            s = s.substring(0, dash);
        }
        String[] parts = s.split("\\.");
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                nums[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return nums;
    }
}

package io.github.homelouis.carops;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.security.MessageDigest;

/** A newer release on GitHub, already downloaded and checked. */
final class Update {
    static final String RESULT = "io.github.homelouis.carops.INSTALL_RESULT";
    private static final String REPO = "earthin88888-cmyk/CarOpsLauncher", APK = "carops-launcher.apk";
    private static final int MAX = 50_000_000;

    final String version, notes;
    private final File apk;

    private Update(String version, String notes, File apk) { this.version = version; this.notes = notes; this.apk = apk; }

    static String current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
    }

    /** Blocking: call it off the main thread. Null when this is the newest version. */
    static Update find(Context c) throws Exception {
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        get("https://api.github.com/repos/" + REPO + "/releases/latest", json, 1_000_000);
        JSONObject release = new JSONObject(json.toString("UTF-8"));
        String tag = release.getString("tag_name");
        // Tags are v + version name, which has a fixed width, so text order is time order.
        if (!tag.matches("v\\d{4}\\.\\d\\d\\.\\d\\d\\.\\d{4}") || tag.substring(1).compareTo(current(c)) <= 0) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (!APK.equals(a.getString("name"))) continue;
            File f = new File(c.getCacheDir(), "update.apk");
            try (OutputStream out = new FileOutputStream(f)) { get(a.getString("browser_download_url"), out, MAX); }
            String digest = a.optString("digest");
            if (digest.startsWith("sha256:") && !digest.substring(7).equalsIgnoreCase(sha256(f))) throw new IOException("Download is damaged");
            if (!ours(c, f)) throw new IOException("Release is not a newer build signed with our key");
            return new Update(tag.substring(1), release.isNull("body") ? "" : notes(release.optString("body")), f);
        }
        return null;
    }

    /** Releases hold a "## ไทย" and a "## English" part. Takes the one in the system language, or everything if there is none. */
    static String notes(String body) {
        String text = body.replace("\r", "");
        int from = text.indexOf(Lang.t("## ไทย\n", "## English\n"));
        if (from >= 0) {
            from = text.indexOf('\n', from) + 1;
            int to = text.indexOf("\n## ", from);
            text = to < 0 ? text.substring(from) : text.substring(from, to);
        }
        text = text.replaceAll("(?m)^[-*] ", "•  ").trim();
        return text.length() > 900 ? text.substring(0, 900) + "…" : text;
    }

    /** Android checks the signature again; doing it here avoids demanding an update that cannot be installed. */
    @SuppressWarnings("deprecation") // Android 11 returns no signingInfo for a file.
    private static boolean ours(Context c, File f) throws PackageManager.NameNotFoundException {
        PackageManager pm = c.getPackageManager();
        PackageInfo now = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
        PackageInfo next = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        return next != null && next.packageName.equals(now.packageName) && next.getLongVersionCode() > now.getLongVersionCode()
                && next.signatures != null && next.signatures.length == 1 && next.signatures[0].equals(now.signatures[0]);
    }

    private static void get(String url, OutputStream out, int max) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Not https");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestProperty("User-Agent", "CarOpsLauncher");
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        try (InputStream in = h.getInputStream()) {
            byte[] b = new byte[16384];
            int total = 0;
            for (int n; (n = in.read(b)) > 0; ) {
                if ((total += n) > max) throw new IOException("Too large");
                out.write(b, 0, n);
            }
        } finally { h.disconnect(); }
    }

    private static String sha256(File f) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()))) s.append(String.format("%02x", b));
        return s.toString();
    }

    /** Blocking. The outcome arrives as a RESULT broadcast; Android 11 first asks the owner to confirm. */
    void install(Context c) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (OutputStream out = s.openWrite("app", 0, apk.length())) {
                Files.copy(apk.toPath(), out);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0); // The system adds the result.
            s.commit(PendingIntent.getBroadcast(c, 0, new Intent(RESULT).setPackage(c.getPackageName()), flags).getIntentSender());
        }
    }
}

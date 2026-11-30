package de.aprillerngruppe.kalender;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Auto-Update über GitHub: liest apk/version.json im Repo, lädt eine neuere APK,
 * prüft die SHA-256-Prüfsumme und installiert sie über den PackageInstaller.
 * Android prüft zusätzlich, dass die neue APK mit demselben Schlüssel signiert ist.
 */
public final class Updater {

    private static final String TAG = "AprilUpdate";
    static final String VERSION_URL =
            "https://raw.githubusercontent.com/short1106/Monopoly/ccr-e0bbfa69-tefjd9/apk/version.json";
    private static final long CHECK_EVERY_MS = 60L * 60 * 1000;
    private static final int MAX_APK_BYTES = 30 * 1024 * 1024;

    private Updater() {
    }

    public static final class Info {
        public final long versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String sha256;
        public final String notes;

        Info(long versionCode, String versionName, String apkUrl, String sha256, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.sha256 = sha256;
            this.notes = notes;
        }
    }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences("april_update", Context.MODE_PRIVATE);
    }

    public static long currentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    public static String currentVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    public static boolean canInstall(Context ctx) {
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    public static String lastMessage(Context ctx) {
        return sp(ctx).getString("message", "");
    }

    static void setMessage(Context ctx, String m) {
        sp(ctx).edit().putString("message", m).apply();
    }

    /** Ob seit der letzten Prüfung genug Zeit vergangen ist. */
    public static boolean due(Context ctx) {
        return System.currentTimeMillis() - sp(ctx).getLong("last_check", 0) > CHECK_EVERY_MS;
    }

    /** Liest version.json. Gibt null zurück, wenn es keine neuere Version gibt. Netzwerk, nicht auf dem UI-Thread. */
    public static Info fetchNewer(Context ctx) throws IOException {
        sp(ctx).edit().putLong("last_check", System.currentTimeMillis()).apply();
        String json = new String(get(VERSION_URL + "?t=" + System.currentTimeMillis(), 64 * 1024), StandardCharsets.UTF_8);
        try {
            JSONObject o = new JSONObject(json);
            Info info = new Info(o.getLong("versionCode"), o.optString("versionName", "?"),
                    o.getString("apkUrl"), o.getString("sha256").toLowerCase(java.util.Locale.ROOT), o.optString("notes", ""));
            if (!info.apkUrl.startsWith("https://")) throw new IOException("unsichere update-adresse");
            return info.versionCode > currentVersionCode(ctx) ? info : null;
        } catch (org.json.JSONException e) {
            throw new IOException("version.json ist kaputt", e);
        }
    }

    /** Lädt die APK in den Cache und prüft die Prüfsumme. */
    public static File download(Context ctx, Info info) throws IOException {
        File out = new File(ctx.getCacheDir(), "update-" + info.versionCode + ".apk");
        if (out.exists() && info.sha256.equals(sha256(out))) return out;
        // Versionsnummer anhängen, damit kein zwischengespeicherter alter Stand vom CDN kommt.
        String url = info.apkUrl + (info.apkUrl.contains("?") ? "&" : "?") + "v=" + info.versionCode;
        byte[] data = get(url, MAX_APK_BYTES);
        try (OutputStream os = new FileOutputStream(out)) {
            os.write(data);
        }
        String actual = sha256(out);
        if (!info.sha256.equals(actual)) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            throw new IOException("prüfsumme stimmt nicht, update verworfen");
        }
        return out;
    }

    /**
     * Startet die Installation. Ab Android 12 und wenn die App sich schon einmal selbst
     * aktualisiert hat, läuft das ohne Nachfrage; sonst zeigt Android einen Bestätigungsdialog.
     */
    public static void install(Context ctx, File apk, Info info) throws IOException {
        Context app = ctx.getApplicationContext();
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (OutputStream os = session.openWrite("april-kalender.apk", 0, apk.length());
                 InputStream is = new FileInputStream(apk)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                session.fsync(os);
            }
            Intent intent = new Intent(app, InstallReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(app, id, intent, flags);
            session.commit(pi.getIntentSender());
        }
        setMessage(app, "update auf " + info.versionName + " wird installiert …");
    }

    /** Ob Android das Update ohne Nachfrage installieren lässt (ab Android 12, wenn wir der Installer sind). */
    public static boolean canInstallSilently(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canInstall(ctx)) return false;
        try {
            String installer = ctx.getPackageManager().getInstallSourceInfo(ctx.getPackageName()).getInstallingPackageName();
            return ctx.getPackageName().equals(installer);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Hintergrund: laden immer, installieren nur, wenn es ohne Nachfrage geht. */
    public static void backgroundCheck(Context ctx) {
        if (!due(ctx)) return;
        try {
            Info info = fetchNewer(ctx);
            if (info == null) return;
            File apk = download(ctx, info);
            if (canInstallSilently(ctx)) {
                install(ctx, apk, info);
            } else {
                setMessage(ctx, "update " + info.versionName + " ist geladen und wird beim nächsten öffnen installiert.");
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Hintergrund-Update fehlgeschlagen", e);
        }
    }

    /** Prüfen, laden, installieren. Beim Öffnen der App (Vordergrund, Dialog erlaubt). */
    public static String checkAndInstall(Context ctx, boolean force) {
        if (!force && !due(ctx)) return null;
        try {
            Info info = fetchNewer(ctx);
            if (info == null) {
                setMessage(ctx, "du hast die neueste version (" + currentVersionName(ctx) + ").");
                return null;
            }
            File apk = download(ctx, info);
            if (!canInstall(ctx)) {
                setMessage(ctx, "update " + info.versionName + " ist geladen. erlaub mir in den einstellungen, updates zu installieren.");
                return "permission";
            }
            install(ctx, apk, info);
            return "installing";
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Update fehlgeschlagen", e);
            setMessage(ctx, "update-check hat nicht geklappt: " + e.getMessage());
            return null;
        }
    }

    private static byte[] get(String url, int maxBytes) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("server antwortet mit " + code);
            try (InputStream is = c.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[65536];
                int n, total = 0;
                while ((n = is.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) throw new IOException("datei zu groß");
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    static String sha256(File f) throws IOException {
        try (InputStream is = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}

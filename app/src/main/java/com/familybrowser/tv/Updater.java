package com.familybrowser.tv;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * KTV keeps itself up to date on TVs where it was installed from a link (the Downloader app), not from a store. A
 * small file next to the usual sites' list on GitHub says which version is newest and where its file is:
 * the file at ktv.updatesUrl (gradle.properties), uploaded with each release.
 *
 * <pre>
 * {"versionCode": 24, "versionName": "2.22", "apk": "https://www.dropbox.com/.../KTV.apk?dl=1", "notes": "..."}
 * </pre>
 *
 * A newer one is offered on My Websites (MainActivity.checkForUpdate). "Update now" downloads it, checks it is KTV
 * at that version, and hands it to Android's installer, which asks once more; Android only installs it over this
 * one when it's signed with the same key, so tiles and saved sign-ins stay. The TV must allow KTV to install apps.
 */
final class Updater {
    static final String SOURCE = BuildConfig.UPDATES_URL;
    static final String ACTION_STATUS = "com.familybrowser.tv.UPDATE_STATUS";

    /** A version of KTV that can be downloaded. */
    static final class Release {
        final int code;
        final String name, apk, notes;

        Release(int code, String name, String apk, String notes) {
            this.code = code;
            this.name = name;
            this.apk = apk;
            this.notes = notes;
        }
    }

    private Updater() {}

    /** The newest release when it is newer than this one (call off the main thread); null if none, or unreadable. */
    static Release newer(int installed) {
        String text = Net.text(SOURCE, 65536);
        Release r = text == null ? null : parse(text);
        return r != null && r.code > installed ? r : null;
    }

    /** A file that reads right: a version number and name, an https address for the file, short notes. */
    static Release parse(String text) {
        try {
            JSONObject o = new JSONObject(text);
            int code = o.optInt("versionCode", 0);
            String name = o.optString("versionName", "").trim(), apk = o.optString("apk", "").trim();
            String notes = o.optString("notes", "").trim();
            if (code <= 0 || name.isEmpty() || name.length() > 20 || !apk.toLowerCase(Locale.ROOT).startsWith("https://")) return null;
            return new Release(code, name, apk, notes.length() > 400 ? notes.substring(0, 400) : notes);
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Downloads the release's file into the app's own storage (call off the main thread). Null unless it is this app
     * (same name) at the release's version.
     */
    static File download(Context c, Release r) {
        File f = new File(c.getCacheDir(), "ktv-update.apk");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(r.apk).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);             // (Dropbox and Drive links forward to the file)
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[65536];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > 150L * 1024 * 1024) return null;      // far bigger than KTV
                }
            }
            PackageInfo p = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
            if (p == null || !c.getPackageName().equals(p.packageName) || versionCode(p) != r.code) {
                f.delete();
                return null;
            }
            return f;
        } catch (IOException | RuntimeException e) {
            f.delete();
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Hands the file to Android's installer (off the main thread). Its answers go to UpdateReceiver. */
    static void install(Context c, File apk) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        try {
            try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite("ktv.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent answer = new Intent(c, UpdateReceiver.class).setAction(ACTION_STATUS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, answer, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            session.abandon();
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        } finally {
            session.close();
        }
    }

    /** This app's version number as installed. */
    static int installed(Context c) {
        try {
            return versionCode(c.getPackageManager().getPackageInfo(c.getPackageName(), 0));
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    @SuppressWarnings("deprecation")
    private static int versionCode(PackageInfo p) {
        return Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
    }

    /** May the TV's installer take files from KTV? (Asked once, in Android's own settings.) */
    static boolean mayInstall(Context c) {
        return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls();
    }
}

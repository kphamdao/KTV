package com.familybrowser.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.io.File;

/**
 * KTV started anew: just as it was (something is stuck), or as if it had just been installed. What is to go is only written
 * down when asked, and goes as KTV starts again, before anything of it is in use: a web engine that runs would write its
 * cookies and saved pages right back.
 */
final class Reset {
    static final int KEEP_ALL = 0, KEEP_SIGN_INS = 1, KEEP_NOTHING = 2;
    private static final String PREFS = "reset", ASKED = "asked";

    /** Ends the app's process (something a test must not do). */
    static Runnable end = () -> Runtime.getRuntime().exit(0);

    /** Closes KTV and starts it again; what: how much of it stays. */
    @SuppressLint("ApplySharedPref")
    static void restart(Activity a, int what) {
        // Settings still on their way to the disk would be lost with the process: an empty commit waits for them.
        for (String name : names(a)) {
            a.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit();
        }
        if (what != KEEP_ALL) a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(ASKED, what).commit();
        a.startActivity(Intent.makeRestartActivityTask(new ComponentName(a, MainActivity.class)).setPackage(a.getPackageName()));
        end.run();
    }

    /** First thing as KTV starts: what was asked to go, goes. */
    @SuppressLint("ApplySharedPref")
    static void atStart(Context c) {
        SharedPreferences asked = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int what = asked.getInt(ASKED, KEEP_ALL);
        if (what == KEEP_ALL) return;
        asked.edit().clear().commit();                 // (first: one that fails halfway isn't tried again at every start)
        for (String name : names(c)) {
            if (!name.equals(PREFS) && !(what == KEEP_SIGN_INS && name.equals(Vault.PREFS))) c.deleteSharedPreferences(name);
        }
        File[] all = c.getDataDir().listFiles();       // the web engine's cookies and pages, pictures, caches
        if (all == null) return;
        for (File f : all) {
            if (!f.getName().equals("shared_prefs") && !f.getName().equals("lib") && !f.getName().equals("code_cache")) delete(f);
        }
    }

    /** Every settings file there is. */
    private static String[] names(Context c) {
        String[] files = new File(c.getDataDir(), "shared_prefs").list((dir, name) -> name.endsWith(".xml"));
        if (files == null) return new String[0];
        for (int i = 0; i < files.length; i++) files[i] = files[i].substring(0, files[i].length() - 4);
        return files;
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File each : in) delete(each);
        if (!f.delete() && f.exists()) android.util.Log.w("KBrowser", "not deleted: " + f.getName());
    }

    private Reset() {
    }
}

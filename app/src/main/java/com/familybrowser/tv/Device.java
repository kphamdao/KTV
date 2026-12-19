package com.familybrowser.tv;

import android.app.ActivityManager;
import android.content.Context;

/**
 * What kind of box KTV runs on. A small one (2 GB of memory, like the base onn 4K; Google TV itself uses about half)
 * gets KTV's light way of working, with the same look: no spare page kept ready (sites open a moment slower), the page
 * the first to go when another app needs memory (it opens again when you come back), fewer site pictures kept in
 * memory. 3 GB boxes (onn 4K Pro) and 4 GB ones (Google TV Streamer) work as before.
 */
final class Device {
    static boolean small;                      // set once at the start

    private Device() {}

    static void look(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(m);
        // A 2 GB box reports about 1.9 GB, a 3 GB one about 2.8 GB.
        small = am.isLowRamDevice() || (m.totalMem > 0 && m.totalMem < 2_400_000_000L);
        android.util.Log.i("KBrowser", "memory " + m.totalMem / 1_000_000 + " MB" + (small ? ": the light way" : ""));
    }
}

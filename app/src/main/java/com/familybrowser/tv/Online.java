package com.familybrowser.tv;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

/**
 * Is the TV on the internet, and a call when it's back. A TV that has just woken up takes a few seconds to join the
 * Wi-Fi again: a page opened in that moment fails, and should open by itself once the TV is back on.
 */
final class Online {
    private Online() {}

    /** False only when the TV clearly has no connection (no network, or one without the internet). */
    static boolean now(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm == null) return true;
        try {
            Network n = cm.getActiveNetwork();
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (RuntimeException e) {                      // (a missing permission on an odd box): assume online
            return true;
        }
    }

    /**
     * Runs then once, on the main thread, a moment after the TV is back on the internet. Returns what stops the
     * waiting (safe to call more than once, and after it ran).
     */
    static Runnable whenBack(Context c, Runnable then) {
        return new Waiting(c, then).start();
    }

    private static final class Waiting extends ConnectivityManager.NetworkCallback {
        private final Context c;
        private final Runnable then;
        private final ConnectivityManager cm;
        private final Handler main = new Handler(Looper.getMainLooper());
        private boolean done, listening;

        Waiting(Context c, Runnable then) {
            this.c = c;
            this.then = then;
            cm = c.getSystemService(ConnectivityManager.class);
        }

        Runnable start() {
            try {
                if (cm != null) {
                    cm.registerDefaultNetworkCallback(this);
                    listening = true;
                }
            } catch (RuntimeException e) {
                // too many callbacks, or no permission: the check every 20 s still works
            }
            main.postDelayed(this::check, 20000);
            return this::stop;                              // (called on the main thread)
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            // Android's own check that the internet answers, then 1.5 s more for names to work everywhere.
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) main.postDelayed(this::go, 1500);
        }

        /** A network that never gets Android's check (it's blocked on some home networks): try anyway. */
        private void check() {
            if (done) return;
            if (now(c)) go();
            else main.postDelayed(this::check, 20000);
        }

        private void go() {
            if (done) return;
            stop();
            then.run();
        }

        private void stop() {
            done = true;
            main.removeCallbacksAndMessages(null);
            if (!listening) return;
            listening = false;
            try {
                cm.unregisterNetworkCallback(this);
            } catch (RuntimeException e) {
                // already gone
            }
        }
    }
}

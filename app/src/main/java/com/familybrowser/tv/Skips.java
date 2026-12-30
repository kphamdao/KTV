package com.familybrowser.tv;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Locale;

/**
 * Skipping with Left/Right. A press skips at once, as before. Presses that follow it quickly, or an arrow held down,
 * add up and go as one jump when they stop: each jump makes a streaming site fetch the video again (a held arrow
 * made it stutter through a dozen jumps); the screen shows where it will land meanwhile.
 */
final class Skips {
    interface Seek {
        /** Skips this many seconds now. */
        void by(int seconds);
    }

    interface Show {
        /** Shows the skips gathered so far (not done yet). */
        void gathered(int seconds, String label);
    }

    static final long HELD_EVERY = 280;      // a held arrow: about 4 skips a second
    static final long FOLLOWS = 900;         // a press this soon after the last one adds to it
    static final long QUIET = 450;           // ...and the gathered jump goes this long after the last one

    private final Seek seek;
    private final Show show;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable go = this::go;
    private long lastPress, lastCounted;
    private int pending;

    Skips(Seek seek, Show show) {
        this.seek = seek;
        this.show = show;
    }

    /** An arrow press: direction -1 or 1, repeat as the key event's. */
    void press(int direction, int repeat) {
        long now = SystemClock.uptimeMillis();
        if (repeat > 0 && now - lastCounted < HELD_EVERY) return;
        boolean follows = lastPress != 0 && now - lastPress < FOLLOWS;
        lastPress = now;
        lastCounted = now;
        int seconds = direction * (repeat > 12 ? 30 : 10);
        if (!follows && pending == 0) {              // a single press: at once
            seek.by(seconds);
            return;
        }
        pending += seconds;
        handler.removeCallbacks(go);
        if (pending == 0) {                          // back where it started
            show.gathered(0, "");
            return;
        }
        show.gathered(pending, label(pending));
        handler.postDelayed(go, QUIET);
    }

    /** Lets a gathered jump go now (the video left the screen, or the viewer did something else). */
    void flush() {
        handler.removeCallbacks(go);
        go();
    }

    /** Forgets a gathered jump without doing it. */
    void cancel() {
        handler.removeCallbacks(go);
        pending = 0;
        lastPress = 0;
    }

    private void go() {
        int s = pending;
        pending = 0;
        if (s != 0) seek.by(s);
    }

    /** "+10 seconds", "−2 minutes", "+1:30 minutes". */
    static String label(int seconds) {
        String sign = seconds < 0 ? "−" : "+";
        int a = Math.abs(seconds);
        if (a < 60) return sign + a + " seconds";
        if (a % 60 == 0) return sign + a / 60 + (a == 60 ? " minute" : " minutes");
        return sign + String.format(Locale.ROOT, "%d:%02d", a / 60, a % 60) + " minutes";
    }
}

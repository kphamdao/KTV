package com.familybrowser.tv;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

/**
 * Turns the raw down/up events of one remote button into "tap" or "hold".
 *
 * Rules that keep it safe:
 *  - A release only counts if we also saw the press (a release left over from
 *    another screen, dialog or the keyboard does nothing).
 *  - After a hold has fired, the release does nothing.
 *  - Cancelled releases do nothing.
 */
final class HoldKey {
    static final int HOLD_MS = 700;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable onTap;
    private final Runnable onHold;
    private final Runnable timer = this::fireHold;
    private boolean down;

    HoldKey(Runnable onTap, Runnable onHold) {
        this.onTap = onTap;
        this.onHold = onHold;
    }

    void handle(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) return;   // auto-repeat while held
            reset();
            down = true;
            handler.postDelayed(timer, HOLD_MS);
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (!down) return;
            reset();
            if (event.isCanceled()) return;
            // If the app was too busy for the timer to fire, trust the event's own clock.
            boolean held = event.getEventTime() - event.getDownTime() >= HOLD_MS;
            (held ? onHold : onTap).run();
        }
    }

    boolean isDown() {
        return down;
    }

    /** Forgets the current press; its release will be ignored. */
    void reset() {
        handler.removeCallbacks(timer);
        down = false;
    }

    private void fireHold() {
        if (!down) return;
        down = false;              // so the coming release is ignored
        onHold.run();
    }
}

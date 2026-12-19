package com.familybrowser.tv;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/** Anything that opens on top: a side panel, the typing screen, the browser bar. */
abstract class Overlay {
    final FrameLayout root;
    Overlays stack;                    // set when shown
    private View lastFocus;

    Overlay(Context c, int shade) {
        root = new FrameLayout(c);
        root.setBackgroundColor(shade);
        root.setClickable(true);       // nothing underneath can be clicked
    }

    /** The view that gets the focus first. */
    abstract View firstFocus();

    /** Return true if Back was used up (otherwise the overlay closes). */
    boolean onBack() {
        return false;
    }

    /** Return true if the arrow was used up (otherwise the focus moves normally). */
    boolean onArrow(int arrow) {
        return false;
    }

    /** Gets every key first (except Back). Return true if it was used up. */
    boolean onKey(android.view.KeyEvent event) {
        return false;
    }

    void onShown() {}

    /** Called once, however it was closed. */
    void onClosed() {}

    void close() {
        if (stack != null) stack.remove(this);
    }

    void rememberFocus() {
        lastFocus = root.findFocus();
    }

    void takeFocus() {
        View v = lastFocus != null && lastFocus.isShown() ? lastFocus : firstFocus();
        if (v != null) v.requestFocus();
    }
}

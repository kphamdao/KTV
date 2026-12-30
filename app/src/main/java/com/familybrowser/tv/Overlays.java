package com.familybrowser.tv;

import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/** The stack of open overlays. Only the top one can get the focus. */
final class Overlays {
    interface Listener {
        /** Called after any overlay opened or closed. */
        void onOverlaysChanged();
    }

    private final FrameLayout layer;
    private final ViewGroup[] below;          // the screens underneath
    private final Listener listener;
    private final List<Overlay> open = new ArrayList<>();

    Overlays(FrameLayout layer, Listener listener, ViewGroup... below) {
        this.layer = layer;
        this.below = below;
        this.listener = listener;
    }

    boolean any() {
        return !open.isEmpty();
    }

    Overlay top() {
        return open.isEmpty() ? null : open.get(open.size() - 1);
    }

    void show(Overlay o) {
        // A panel must not open under the TV keyboard: the keyboard would get the buttons.
        android.view.inputmethod.InputMethodManager keyboard = layer.getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null && !(o instanceof Entry)) keyboard.hideSoftInputFromWindow(layer.getWindowToken(), 0);
        if (any()) top().rememberFocus();
        o.stack = this;
        open.add(o);
        if (o.root.getParent() != null) layer.removeView(o.root);
        layer.addView(o.root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        o.root.setAlpha(0);
        o.root.animate().alpha(1).setDuration(140);
        blockOthers();
        o.takeFocus();
        o.onShown();
        listener.onOverlaysChanged();
    }

    void remove(Overlay o) {
        if (!open.remove(o)) return;
        o.stack = null;
        o.root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);     // (on its way out: no buttons for it)
        o.root.setClickable(false);
        o.leave(() -> {
            if (o.stack == null) layer.removeView(o.root);      // (not if it was shown again meanwhile)
        });
        blockOthers();
        if (any()) top().takeFocus();
        o.onClosed();
        listener.onOverlaysChanged();
    }

    void closeAll() {
        while (any()) remove(top());
    }

    private void blockOthers() {
        for (ViewGroup g : below) {
            g.setDescendantFocusability(any() ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        for (Overlay o : open) {
            o.root.setDescendantFocusability(o == top() ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
    }
}

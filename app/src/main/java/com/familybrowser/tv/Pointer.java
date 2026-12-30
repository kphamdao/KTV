package com.familybrowser.tv;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Arrays;

/**
 * The mouse-style pointer: movement, clicking, edge scrolling and auto-hide.
 * Everything here runs on the main thread.
 */
final class Pointer {
    static final int LEFT = 0, UP = 1, RIGHT = 2, DOWN = 3;

    /** What the pointer is over: a web page or a full-screen video. */
    interface Target {
        /** The view that should receive clicks and scrolling right now. */
        View touchTarget();

        /** Scrolls whatever is under the given point sideways; positive = to the right. */
        void scrollSideways(float x, float y, float pixels);
    }

    interface Listener {
        /** The pointer came to rest (time to look at what is under it). */
        void onRest(float x, float y);

        /** Up was pressed, or is being held, while already at the top edge. */
        void onPushTop(float x, float y);
    }

    // Speeds are in dp per second (the screen is about 960 dp wide). A press starts gently for
    // a moment, so short taps stay precise, then speeds up quickly: across the screen in ~1.2 s.
    private static final float MOVE_SLOW = 180, MOVE_FAST = 1500, MOVE_RAMP_SEC = 0.7f, MOVE_EASE_SEC = 0.12f;
    private static final float SCROLL_SLOW = 450, SCROLL_FAST = 1500, SCROLL_RAMP_SEC = 1.4f;
    private static final float TAP_MOVE_DP = 4, TAP_SCROLL_DP = 40;
    private static final int REST_MS = 140;

    private final View area;          // the whole screen area the pointer lives in
    private final PointerView arrow;
    private final Target target;
    private final Listener listener;
    private final float dp;
    private final float wheelStep;    // pixels scrolled by one "wheel click"
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hideNow;
    private final Runnable rest = this::atRest;
    private final Runnable hoverLater = this::hover;

    private final boolean[] held = new boolean[4];
    private float x, y, speed = 1;
    private int hideAfter = 8000;
    private boolean pushedTop;        // onPushTop already sent for this press
    private long moveStart;           // when the current arrow hold began
    private long edgeStart;           // when the pointer began pushing the edge (0 = not pushing)
    private long lastFrame;           // 0 = movement loop not running

    private View touchView;           // non-null while OK is held down on a page
    private long touchDownTime;

    Pointer(View area, PointerView arrow, Target target, Listener listener) {
        this.area = area;
        this.arrow = arrow;
        this.target = target;
        this.listener = listener;
        dp = area.getResources().getDisplayMetrics().density;
        wheelStep = Build.VERSION.SDK_INT >= 26
                ? ViewConfiguration.get(area.getContext()).getScaledVerticalScrollFactor() : 64 * dp;
        // The area shrinks while the on-screen keyboard is open: stay inside it.
        area.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) place(x, y);
        });
    }

    void setSpeed(float factor) {
        speed = factor;
    }

    void setHideAfter(int milliseconds) {
        hideAfter = milliseconds;
    }

    float x() {
        return x;
    }

    float y() {
        return y;
    }

    boolean isVisible() {
        return arrow.getVisibility() == View.VISIBLE;
    }

    // ------------------------------------------------------------ arrows

    void arrowDown(int direction) {
        wake();
        if (held[direction]) return;
        boolean first = !anyHeld();
        held[direction] = true;
        if (first) {
            moveStart = SystemClock.uptimeMillis();
            edgeStart = 0;
            pushedTop = false;
        }
        // A new press of Up when already at the very top asks for the menu. (Holding Up into the
        // top doesn't: that is how people reach a site's own menu bar, and it would cover it.)
        if (direction == UP && y <= 0) pushTop();
        // Even the shortest tap does something.
        float dx = direction == LEFT ? -1 : direction == RIGHT ? 1 : 0;
        float dy = direction == UP ? -1 : direction == DOWN ? 1 : 0;
        push(dx * TAP_MOVE_DP * dp, dy * TAP_MOVE_DP * dp, TAP_SCROLL_DP * dp);
        if (lastFrame == 0) {
            lastFrame = System.nanoTime();
            Choreographer.getInstance().postFrameCallback(frame);
        }
    }

    void arrowUp(int direction) {
        held[direction] = false;
        wake();
    }

    private boolean anyHeld() {
        return held[LEFT] || held[UP] || held[RIGHT] || held[DOWN];
    }

    /** Runs once per screen frame while an arrow is held. */
    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long now) {
            if (!anyHeld()) {
                lastFrame = 0;
                return;
            }
            // Cap the time step so a hiccup doesn't make the pointer jump.
            float seconds = Math.max(0, Math.min(0.05f, (now - lastFrame) / 1e9f));
            lastFrame = now;
            long time = SystemClock.uptimeMillis();
            float heldFor = (time - moveStart) / 1000f;
            float move = speed * ramp(MOVE_SLOW, MOVE_FAST, Math.max(0, heldFor - MOVE_EASE_SEC) / MOVE_RAMP_SEC);
            float scroll = edgeStart == 0 ? 0
                    : speed * ramp(SCROLL_SLOW, SCROLL_FAST, (time - edgeStart) / 1000f / SCROLL_RAMP_SEC);
            float dx = (held[RIGHT] ? 1 : 0) - (held[LEFT] ? 1 : 0);
            float dy = (held[DOWN] ? 1 : 0) - (held[UP] ? 1 : 0);
            float step = move * dp * seconds;
            push(dx * step, dy * step, scroll * dp * seconds);
            wake();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void pushTop() {
        if (pushedTop || touchView != null) return;
        pushedTop = true;
        listener.onPushTop(x, y);
    }

    private static float ramp(float slow, float fast, float t) {
        t = Math.min(1, t);
        return slow + (fast - slow) * t * t;
    }

    /** Moves the pointer; whatever would go past the edge becomes scrolling. */
    private void push(float dx, float dy, float scroll) {
        float wantX = x + dx, wantY = y + dy;
        place(wantX, wantY);
        boolean edgeX = wantX != x, edgeY = wantY != y;
        if (edgeX || edgeY) {
            if (edgeStart == 0) edgeStart = SystemClock.uptimeMillis();
            if (touchView == null && scroll > 0) {
                scroll(edgeX ? Math.signum(dx) * scroll : 0, edgeY ? Math.signum(dy) * scroll : 0);
            }
        } else {
            edgeStart = 0;
        }
        // Moving while OK is held drags, like a finger would.
        if (touchView != null) sendTouch(MotionEvent.ACTION_MOVE);
    }

    private void place(float newX, float newY) {
        put(newX, newY);
        arrow.animate().cancel();
        arrow.setTranslationX(x - arrow.tip());
        arrow.setTranslationY(y - arrow.tip());
        arrow.setAlpha(1);
        hover();
    }

    private void put(float newX, float newY) {
        x = Math.max(0, Math.min(area.getWidth() - 1, newX));
        y = Math.max(0, Math.min(area.getHeight() - 1, newY));
        arrow.setFlip(x > area.getWidth() - 22 * dp, y > area.getHeight() - 28 * dp);
        handler.removeCallbacks(hoverLater);
    }

    /**
     * Moves an invisible mouse along with the pointer, so pages see it hover: menus open,
     * cards flip to show their buttons, players show their controls. Clicks stay finger taps
     * (those bring up the TV keyboard and allow long presses).
     */
    private void hover() {
        if (touchView != null) return;                   // a press is going on: the finger leads
        View view = target.touchTarget();
        if (view == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent event = event(now, now, MotionEvent.ACTION_HOVER_MOVE, coords(),
                MotionEvent.TOOL_TYPE_MOUSE, InputDevice.SOURCE_MOUSE);
        view.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    /** Scrolls most of a screen up (-1) or down (+1), in small steps so it looks smooth. */
    void scrollPage(int direction) {
        float step = direction * area.getHeight() * 0.8f / 16;
        for (int i = 0; i < 16; i++) handler.postDelayed(() -> scroll(0, step), i * 16L);
    }

    /**
     * Up and down: sends a mouse-wheel event at the pointer. The browser engine then finds
     * the right thing to scroll itself: an inner area, a frame, or else the page.
     * Positive amounts scroll right / down.
     */
    private void scroll(float pixelsX, float pixelsY) {
        if (pixelsX != 0) target.scrollSideways(x, y, pixelsX);
        View view = target.touchTarget();
        if (view == null || pixelsY == 0) return;
        MotionEvent.PointerCoords coords = coords();
        coords.setAxisValue(MotionEvent.AXIS_VSCROLL, -pixelsY / wheelStep);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = event(now, now, MotionEvent.ACTION_SCROLL, coords,
                MotionEvent.TOOL_TYPE_MOUSE, InputDevice.SOURCE_MOUSE);
        view.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    // ------------------------------------------------------------ OK button

    void touchDown() {
        wake();
        touchCancel();
        touchView = target.touchTarget();
        if (touchView == null) return;
        // The page must have focus for the TV keyboard to open. Only ask when it hasn't: asking
        // again is what can make WebView jump to the page's first link (see Browser.create).
        if (!touchView.hasFocus()) touchView.requestFocus();
        touchDownTime = SystemClock.uptimeMillis();
        arrow.setPressed(true);
        sendTouch(MotionEvent.ACTION_DOWN);
    }

    void touchUp() {
        wake();
        if (touchView == null) return; // a release whose press we never saw
        sendTouch(MotionEvent.ACTION_UP);
        touchView = null;
        arrow.setPressed(false);
    }

    void touchCancel() {
        if (touchView == null) return;
        sendTouch(MotionEvent.ACTION_CANCEL);
        touchView = null;
        arrow.setPressed(false);
    }

    private void sendTouch(int action) {
        MotionEvent event = event(touchDownTime, SystemClock.uptimeMillis(), action, coords(),
                MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN);
        touchView.dispatchTouchEvent(event);
        event.recycle();
    }

    private MotionEvent.PointerCoords coords() {
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x;
        c.y = y;
        c.pressure = 1;
        c.size = 1;
        return c;
    }

    private static MotionEvent event(long downTime, long time, int action,
                                     MotionEvent.PointerCoords coords, int tool, int source) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = tool;
        return MotionEvent.obtain(downTime, time, action, 1,
                new MotionEvent.PointerProperties[]{p}, new MotionEvent.PointerCoords[]{coords},
                0, 0, 1, 1, 0, 0, source, 0);
    }

    /** One quick tap somewhere (0..1 of the screen), without moving or showing the pointer. */
    void tapAt(float fractionX, float fractionY) {
        View view = target.touchTarget();
        if (view == null || touchView != null) return;
        MotionEvent.PointerCoords c = coords();
        c.x = area.getWidth() * fractionX;
        c.y = area.getHeight() * fractionY;
        long start = SystemClock.uptimeMillis();
        MotionEvent down = event(start, start, MotionEvent.ACTION_DOWN, c, MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN);
        view.dispatchTouchEvent(down);
        down.recycle();
        handler.postDelayed(() -> {
            MotionEvent up = event(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, c, MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN);
            view.dispatchTouchEvent(up);
            up.recycle();
        }, 70);
    }

    // ------------------------------------------------------------ showing and hiding

    /** Moves the pointer to a spot on the screen (in pixels) and shows it. */
    void moveTo(float px, float py) {
        place(px, py);
        wake();
    }

    /**
     * To something an arrow jumped to: there at once for a click, gliding there for the eye. pageMs: how long the page
     * still moves to bring it there (the page sees the mouse when it has arrived, not over what passes under it).
     * outlined: the yellow outline says where OK goes, so the arrow itself steps back, off the picture or the words it
     * would cover; it's back as soon as the pointer moves by itself.
     */
    void glideTo(float px, float py, int pageMs, boolean outlined) {
        boolean seen = isVisible() && arrow.getAlpha() > 0.1f && Ui.moves();
        put(px, py);
        arrow.animate().cancel();
        if (!seen) {
            arrow.setTranslationX(x - arrow.tip());
            arrow.setTranslationY(y - arrow.tip());
            arrow.setAlpha(0);
        }
        arrow.animate().translationX(x - arrow.tip()).translationY(y - arrow.tip()).alpha(outlined ? 0 : 1)
                .setDuration(Math.max(140, pageMs)).setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        if (pageMs > 0) handler.postDelayed(hoverLater, pageMs + 20);
        else hover();
        wake();
    }

    /** It stays where it is, a while longer. */
    void stay() {
        wake();
    }

    /** Puts the pointer somewhere (0..1 of the screen) and shows it. */
    void showAt(float fractionX, float fractionY) {
        place(area.getWidth() * fractionX, area.getHeight() * fractionY);
        wake();
    }

    /** A site is opening: the first arrow starts from the middle, also when it comes before the page does. */
    void toMiddle() {
        put(area.getWidth() / 2f, area.getHeight() / 2f);
    }

    /** Lets go of every button and hides the pointer. */
    void stop() {
        releaseAll();
        hideNow();
    }

    /** Lets go of every button (used when another window takes over). */
    void releaseAll() {
        Arrays.fill(held, false);
        touchCancel();
    }

    private void wake() {
        arrow.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, hideAfter);
        handler.removeCallbacks(rest);
        handler.postDelayed(rest, REST_MS);
    }

    private void atRest() {
        if (isVisible() && !anyHeld() && touchView == null) listener.onRest(x, y);
    }

    void hideNow() {
        handler.removeCallbacks(hide);
        handler.removeCallbacks(rest);
        handler.removeCallbacks(hoverLater);
        arrow.animate().cancel();
        arrow.setVisibility(View.GONE);
    }
}

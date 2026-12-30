package com.familybrowser.tv;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * The yellow outline round what an arrow jumped to on a page. It glides from one thing to the next (as the TV's own
 * menus do) instead of vanishing here and appearing there, keeps step with a page that scrolls under it, and gives a
 * little when OK is pressed.
 */
final class Ring extends View {
    private static final int GLIDE_MS = 140, FADE_MS = 130;
    // The engine's own smooth scroll (a box inside the page) moves this way.
    private static final TimeInterpolator WITH_BOX = new PathInterpolator(0.42f, 0, 0.58f, 1);

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF from = new RectF(), now = new RectF(), to = new RectF(), drawn = new RectF();
    private final float pad, radius, room;                     // room: for the glow, round the line
    private ValueAnimator move;
    private boolean on;

    Ring(Context c) {
        super(c);
        pad = Ui.px(c, 6);
        radius = Ui.px(c, 14);
        room = Ui.px(c, 8);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.px(c, 4));
        line.setColor(c.getColor(R.color.focus));
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(Ui.px(c, 10));
        glow.setColor((c.getColor(R.color.focus) & 0x00FFFFFF) | 0x38000000);
        setVisibility(GONE);
    }

    boolean isOn() {
        return on;
    }

    /** What it is round (or on its way to), in pixels of the screen. */
    RectF box() {
        return new RectF(to);
    }

    /** Round this box now. pageMs, boxMs: how long the page, or a box inside it, glides to bring it there (0: it stays). */
    void show(float left, float top, float right, float bottom, int pageMs, int boxMs) {
        boolean was = on;
        on = true;
        to.set(left, top, right, bottom);
        stop();
        if (!was || !Ui.moves()) {
            now.set(to);
            place();
            setVisibility(VISIBLE);
            if (!was) {
                setAlpha(0);
                setScaleX(1.05f);
                setScaleY(1.05f);
            }
            // With the page on its way there, it comes up as the thing arrives, not over what is passing.
            animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(was ? 0 : Math.max(pageMs, boxMs) / 2).setDuration(FADE_MS).withEndAction(null);
            return;
        }
        animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(0).setDuration(60).withEndAction(null);
        from.set(now);
        move = ValueAnimator.ofFloat(0, 1);
        move.setDuration(Math.max(GLIDE_MS, Math.max(pageMs, boxMs)));
        move.setInterpolator(boxMs > pageMs ? WITH_BOX : Browser.GLIDE);       // the same way as the page: they arrive together
        move.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            now.set(mix(from.left, to.left, t), mix(from.top, to.top, t), mix(from.right, to.right, t), mix(from.bottom, to.bottom, t));
            place();
        });
        move.start();
    }

    void hide() {
        if (!on) return;
        on = false;
        stop();
        animate().alpha(0).setStartDelay(0).setDuration(FADE_MS).withEndAction(() -> {
            if (!on) setVisibility(GONE);
        });
    }

    /** OK went down on what it is round, or came up again. */
    void press(boolean down) {
        if (!on) return;
        animate().scaleX(down ? 0.965f : 1).scaleY(down ? 0.965f : 1).setStartDelay(0).setDuration(down ? 60 : 110).withEndAction(null);
    }

    /** Nothing more that way: a little nudge towards it and back. */
    void bump(int dx, int dy) {
        if (!on || !Ui.moves()) return;
        float far = Ui.px(getContext(), 9);
        animate().translationX(dx * far).translationY(dy * far).setStartDelay(0).setDuration(70)
                .withEndAction(() -> animate().translationX(0).translationY(0).setDuration(120).withEndAction(null));
    }

    /** What was clicked is on its way (another page): it breathes until it's moved or hidden, or for 6 seconds. */
    void await() {
        if (!on || !Ui.moves()) return;
        if (move != null) move.end();
        move = ValueAnimator.ofFloat(1, 0.35f);
        move.setDuration(420);
        move.setStartDelay(180);
        move.setRepeatMode(ValueAnimator.REVERSE);
        move.setRepeatCount(13);
        move.addUpdateListener(a -> setAlpha((float) a.getAnimatedValue()));
        move.start();
    }

    private void stop() {
        if (move != null) move.cancel();
        move = null;
        animate().cancel();
        setTranslationX(0);
        setTranslationY(0);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Only as big as what it is round: the screen repaints just there while it moves. */
    private void place() {
        layout(0, 0, 0, 0);
        setPivotX(getWidth() / 2f);
        setPivotY(getHeight() / 2f);
        invalidate();
    }

    /** It is where it says, whatever its parent asks (a layout for something else must not move it). */
    @Override
    public void layout(int l, int t, int r, int b) {
        float out = pad + room;
        super.layout((int) Math.floor(now.left - out), (int) Math.floor(now.top - out),
                (int) Math.ceil(now.right + out), (int) Math.ceil(now.bottom + out));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        drawn.set(now);
        drawn.offset(-getLeft(), -getTop());
        drawn.inset(-pad + line.getStrokeWidth() / 2, -pad + line.getStrokeWidth() / 2);
        canvas.drawRoundRect(drawn, radius, radius, glow);
        canvas.drawRoundRect(drawn, radius, radius, line);
    }
}

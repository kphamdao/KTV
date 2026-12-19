package com.familybrowser.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Draws the pointer: an arrow, a glowing ring over things you can click, or a text bar. */
final class PointerView extends View {
    static final int ARROW = 0, CLICK = 1, TEXT = 2;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private int kind = ARROW;
    private float scale = 1;
    private boolean flipX, flipY;           // near the right or bottom edge the arrow points the other way

    PointerView(Context context) {
        super(context);
        fill.setColor(0xFFFFFFFF);
        fill.setShadowLayer(Ui.px(context, 3), 0, Ui.px(context, 1), 0x99000000);
        edge.setColor(0xFF060A16);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.ROUND);
        edge.setStrokeWidth(Ui.px(context, 1.6f));
        glow.setColor(0x59FFCF5A);
        setFocusable(false);
    }

    /** Distance from the view's corner to the pointer's tip: the middle, so the arrow fits whichever way it points. */
    float tip() {
        return Ui.px(getContext(), 40);
    }

    void setKind(int newKind) {
        if (kind == newKind) return;
        kind = newKind;
        invalidate();
    }

    /** Mirrors the arrow so it stays on screen at the right and bottom edges. */
    void setFlip(boolean x, boolean y) {
        if (x == flipX && y == flipY) return;
        flipX = x;
        flipY = y;
        invalidate();
    }

    void setScale(float newScale) {
        scale = newScale;
        invalidate();
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float t = tip(), u = Ui.px(getContext(), 1.25f) * scale;
        if (kind == TEXT) {
            canvas.drawRoundRect(t - 1.6f * u, t - 12 * u, t + 1.6f * u, t + 12 * u, 2 * u, 2 * u, fill);
            canvas.drawRoundRect(t - 1.6f * u, t - 12 * u, t + 1.6f * u, t + 12 * u, 2 * u, 2 * u, edge);
            return;
        }
        if (kind == CLICK || isPressed()) canvas.drawCircle(t, t, (isPressed() ? 10 : 13) * u, glow);
        canvas.scale(flipX ? -1 : 1, flipY ? -1 : 1, t, t);
        arrow.reset();
        arrow.moveTo(t, t);
        arrow.lineTo(t, t + 17 * u);
        arrow.lineTo(t + 4.2f * u, t + 13.2f * u);
        arrow.lineTo(t + 7 * u, t + 19.6f * u);
        arrow.lineTo(t + 9.8f * u, t + 18.4f * u);
        arrow.lineTo(t + 7.1f * u, t + 12.2f * u);
        arrow.lineTo(t + 12.4f * u, t + 12 * u);
        arrow.close();
        canvas.drawPath(arrow, fill);
        canvas.drawPath(arrow, edge);
    }
}

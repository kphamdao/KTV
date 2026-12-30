package com.familybrowser.tv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

/**
 * The night behind the start screen and "Opening…", as on the app's icon:
 * flat navy and tiny square stars, the same every time, a few of them slowly twinkling, and on the start screen a
 * rare shooting star (every 45 seconds to 2 minutes, at random: rare on purpose). The stars are drawn
 * one by one (a couple of hundred small squares) instead of kept in a picture the size of the screen (8 MB each).
 */
final class NightSky extends Drawable {
    private static final int CREAM = 0xF7ECD9, YELLOW = 0xFFCF5A;
    private final float dot;                       // a star's size in pixels
    private final Paint sky = new Paint(), star = new Paint();
    private int drawnW, drawnH;                    // the size the stars were scattered for
    private float[] still = new float[0];          // x, y of each star that doesn't twinkle
    private int[] stillColour = new int[0];        // and its colour, with its brightness
    private float[] twinkle = new float[0];        // x, y, colour, brightness, pace, start: for each twinkling star
    private final Runnable tick = this::invalidateSelf;
    private final boolean shooting;
    private final java.util.Random random = new java.util.Random();
    private final Paint streak = new Paint(Paint.ANTI_ALIAS_FLAG), head = new Paint();
    private long nextStar, starStart, starLength;     // uptime: when the next star flies; the one flying now
    private float sx, sy, ex, ey;                     // its way across the sky

    NightSky(float dotPx, boolean shootingStars) {
        dot = Math.max(2, Math.round(dotPx));
        shooting = shootingStars;
        streak.setStrokeWidth(dot);
        streak.setStrokeCap(Paint.Cap.BUTT);
        head.setColor(0xFFFFFFFF);
    }

    /** Scatters the stars for this size (the same sky every time) and makes the navy's gradient. */
    private void scatter(int w, int h) {
        drawnW = w;
        drawnH = h;
        sky.setShader(new LinearGradient(0, 0, 0, h, 0xFF0D1528, 0xFF0A1020, Shader.TileMode.CLAMP));
        long[] seed = {0x6B62};                    // "kb": the same sky every time
        float k = h / 1080f;                       // as many stars as the Apple TV's 1920 x 1080 sky, at any size
        int count = Math.max(40, Math.min(400, (int) (w * h / (9000 * k * k))));
        float[] list = new float[(count / 9 + 1) * 6], fixed = new float[count * 2];
        int[] colours = new int[count];
        int n = 0, m = 0;
        for (int i = 0; i < count; i++) {
            float x = next(seed) * w, y = next(seed) * h;
            int colour = (int) (next(seed) * 3) % 3 == 2 ? YELLOW : CREAM;
            float alpha = 0.10f + next(seed) * 0.26f;      // (faint: they lie behind words, and looked like stray dots)
            x = Math.round(x / dot) * dot;
            y = Math.round(y / dot) * dot;
            if (i % 9 == 0) {                      // a few twinkle, slowly, each at its own pace
                list[n++] = x;
                list[n++] = y;
                list[n++] = colour;
                list[n++] = alpha;
                list[n++] = 2.4f + next(seed) * 3;
                list[n++] = next(seed) * 3;
                continue;
            }
            colours[m / 2] = colour | ((int) (alpha * 255) << 24);
            fixed[m++] = x;
            fixed[m++] = y;
        }
        twinkle = java.util.Arrays.copyOf(list, n);
        still = java.util.Arrays.copyOf(fixed, m);
        stillColour = java.util.Arrays.copyOf(colours, m / 2);
    }

    private static float next(long[] seed) {
        seed[0] = seed[0] * 6364136223846793005L + 1442695040888963407L;
        return (float) ((seed[0] >>> 33) % 10000) / 10000;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        if (drawnW != b.width() || drawnH != b.height()) scatter(b.width(), b.height());
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.drawRect(0, 0, b.width(), b.height(), sky);
        for (int i = 0, j = 0; i + 1 < still.length; i += 2, j++) {
            star.setColor(stillColour[j]);
            canvas.drawRect(still[i], still[i + 1], still[i] + dot, still[i + 1] + dot, star);
        }
        canvas.restore();
        float seconds = SystemClock.uptimeMillis() / 1000f;
        for (int i = 0; i + 5 < twinkle.length; i += 6) {
            float pace = twinkle[i + 4], t = (seconds + twinkle[i + 5]) % (2 * pace) / pace;   // 0..2: down and back
            float fade = t < 1 ? t : 2 - t;
            float eased = fade * fade * (3 - 2 * fade);
            float alpha = twinkle[i + 3] + (0.04f - twinkle[i + 3]) * eased;
            star.setColor((int) twinkle[i + 2] | ((int) (alpha * 255) << 24));
            float x = b.left + twinkle[i], y = b.top + twinkle[i + 1];
            canvas.drawRect(x, y, x + dot, y + dot, star);
        }
        boolean flying = shooting && shootingStar(canvas, b);
        unscheduleSelf(tick);
        scheduleSelf(tick, SystemClock.uptimeMillis() + (flying ? 16 : 120));    // only while it's drawn (on screen)
    }

    /**
     * The shooting star, when one is due: a cream streak with a little square head, from somewhere in the top third,
     * down to the left or right at a shallow angle, fading in and out over about a second. True while one flies.
     */
    private boolean shootingStar(Canvas canvas, Rect b) {
        long now = SystemClock.uptimeMillis();
        if (nextStar == 0) nextStar = now + 45000 + random.nextInt(75000);
        if (starStart == 0) {
            if (now < nextStar) return false;
            if (android.os.Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                nextStar = now + 45000 + random.nextInt(75000);           // the TV's "remove animations": none
                return false;
            }
            float w = b.width(), h = b.height(), k = h / 1080f;           // (the Apple TV's sizes, at any screen size)
            double angle = 0.3 + random.nextDouble() * 0.3, length = (300 + random.nextDouble() * 200) * k;
            sx = b.left + w * (0.15f + random.nextFloat() * 0.7f);
            sy = b.top + h * (0.03f + random.nextFloat() * 0.27f);
            ex = sx + (float) (Math.cos(angle) * length) * (random.nextBoolean() ? 1 : -1);
            ey = sy + (float) (Math.sin(angle) * length);
            starStart = now;
            starLength = 900 + random.nextInt(400);
        }
        float t = (now - starStart) / (float) starLength;
        if (t >= 1) {
            starStart = 0;
            nextStar = now + 45000 + random.nextInt(75000);
            return false;
        }
        float eased = t * t;                                              // (gathering speed)
        float fade = t < 0.15f ? t / 0.15f : t < 0.6f ? 1 : 1 - (t - 0.6f) / 0.4f;
        float hx = sx + (ex - sx) * eased, hy = sy + (ey - sy) * eased;
        double dir = Math.atan2(ey - sy, ex - sx);
        float tail = 180 * (b.height() / 1080f);
        float tx = hx - (float) Math.cos(dir) * tail, ty = hy - (float) Math.sin(dir) * tail;
        int alpha = (int) (fade * 255);
        streak.setShader(new LinearGradient(tx, ty, hx, hy, CREAM, (alpha << 24) | CREAM, Shader.TileMode.CLAMP));
        canvas.drawLine(tx, ty, hx, hy, streak);
        head.setAlpha(alpha);
        float r = dot * 0.85f;
        canvas.drawRect(hx - r, hy - r, hx + r, hy + r, head);
        return true;
    }

    @Override
    public void setAlpha(int alpha) {}

    @Override
    public void setColorFilter(ColorFilter filter) {}

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}

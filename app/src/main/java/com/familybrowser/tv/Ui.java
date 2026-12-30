package com.familybrowser.tv;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small helpers so every screen uses the same fonts, colors and shapes, KTV's look: a navy night, panels edged with thin lines, square corners (softly rounded
 * tiles), hard offset shadows (near-black, or blue under what's chosen), cream text, yellow for whatever is chosen,
 * Pixelify Sans for headings and Figtree for the rest. (The Apple TV's points are these dp doubled.)
 */
final class Ui {
    static final int REGULAR = 0, MEDIUM = 1, BOLD = 2, SEMIBOLD = 3;
    private static final Typeface[] FONTS = new Typeface[4];
    private static Typeface pixel;

    private Ui() {}

    static void loadFonts(AssetManager assets) {
        if (FONTS[0] != null) return;
        int[] weights = {450, 600, 750, 680};
        for (int i = 0; i < FONTS.length; i++) {
            Typeface font = null;
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    font = new Typeface.Builder(assets, "fonts/figtree.ttf")
                            .setFontVariationSettings("'wght' " + weights[i]).build();
                } else {
                    font = Typeface.createFromAsset(assets, "fonts/figtree.ttf");
                }
            } catch (RuntimeException e) {
                // fall through to the system font
            }
            FONTS[i] = font != null ? font : i == 0 ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD;
        }
        try {
            pixel = Build.VERSION.SDK_INT >= 26
                    ? new Typeface.Builder(assets, "fonts/pixelify.ttf").setFontVariationSettings("'wght' 700").build()
                    : Typeface.createFromAsset(assets, "fonts/pixelify.ttf");
        } catch (RuntimeException e) {
            pixel = null;                       // Figtree instead
        }
    }

    static Typeface font(int weight) {
        return FONTS[weight] != null ? FONTS[weight] : Typeface.DEFAULT;
    }

    /** Pixelify Sans (the site's pixel face), for headings; bold Figtree if it isn't there. */
    static Typeface pixel() {
        return pixel != null ? pixel : font(BOLD);
    }

    /** A heading in the site's way: pixel letters with a hard near-black shadow. */
    static TextView heading(Context c, CharSequence value, float sp) {
        TextView t = text(c, value, sp, R.color.text, BOLD);
        t.setTypeface(pixel());
        t.setFontFeatureSettings("'liga' 0");      // (its joined "fi" reads as an A: "crackstreams.A")
        float d = sp * 0.07f * c.getResources().getDisplayMetrics().density;
        t.setShadowLayer(0.01f, d, d, c.getColor(R.color.ink));       // (a radius of 0 would draw no shadow)
        return t;
    }

    /** A remote button's name as a key cap, for the hints along the bottom ("OK  Open"). */
    static TextView keyCap(Context c, String key) {
        TextView cap = text(c, key, 13, R.color.text, BOLD);
        cap.setGravity(android.view.Gravity.CENTER);
        cap.setPadding(px(c, 10), px(c, 2), px(c, 10), px(c, 3));
        cap.setBackground(new Plate(c.getColor(R.color.panel), c.getColor(R.color.line), px(c, 1), 0, 0, 0));
        return cap;
    }

    /**
     * A plate: a fill (or a top-to-bottom gradient), an edge, softly rounded or square, and a hard shadow offset to
     * the bottom right, drawn outside its bounds (so the parent must not clip it).
     */
    static final class Plate extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius, offset;
        private final int top, bottom;
        private final RectF r = new RectF();

        Plate(int color, int edgeColor, float edgeWidth, float radius, int shadowColor, float shadowOffset) {
            this(color, color, edgeColor, edgeWidth, radius, shadowColor, shadowOffset);
        }

        Plate(int top, int bottom, int edgeColor, float edgeWidth, float radius, int shadowColor, float shadowOffset) {
            this.top = top;
            this.bottom = bottom;
            this.radius = radius;
            this.offset = shadowColor == 0 ? 0 : shadowOffset;
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(edgeWidth);
            edge.setColor(edgeWidth > 0 ? edgeColor : 0);
            shade.setColor(shadowColor);
        }

        /** A soft glow all round, drawn outside the plate (the chosen tile's warm starlight, as the Apple TV 1.9.4). */
        Plate glow(int color, float radiusPx) {
            fill.setShadowLayer(radiusPx, 0, 0, color);
            return this;
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            fill.setShader(top == bottom ? null : new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP));
            fill.setColor(top);
        }

        @Override
        public void draw(Canvas canvas) {
            r.set(getBounds());
            if (offset > 0) {
                r.offset(offset, offset);
                canvas.drawRoundRect(r, radius, radius, shade);
                r.offset(-offset, -offset);
            }
            if (Color.alpha(top) > 0 || Color.alpha(bottom) > 0) canvas.drawRoundRect(r, radius, radius, fill);
            if (edge.getColor() != 0) {
                float h = edge.getStrokeWidth() / 2;
                r.inset(h, h);
                canvas.drawRoundRect(r, Math.max(0, radius - h), Math.max(0, radius - h), edge);
            }
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter filter) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Do things move on this TV? (Its "remove animations" setting: then everything is where it goes at once.) */
    static boolean moves() {
        return Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    static int px(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, CharSequence value, float sp, int colorRes, int weight) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(c.getColor(colorRes));
        v.setTypeface(font(weight));
        return v;
    }

    static TextView oneLine(TextView v) {
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(c, radiusDp));
        return g;
    }

    /**
     * A button or row's background: chosen, it turns the site's yellow on a hard near-black shadow (square, as the
     * site; the Apple TV's PillControl). The shadow is drawn outside the view: its parent must not clip it.
     */
    static Drawable focusable(Context c, int normalColor) {
        Drawable on = new Plate(c.getColor(R.color.focus), 0, 0, 0, c.getColor(R.color.ink), px(c, 3));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_selected}, on);
        s.addState(new int[]{}, new Plate(normalColor, 0, 0, 0, 0, 0));
        return s;
    }

    static ImageView icon(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color);
        return v;
    }

    /** Text and icons turn dark on the cream focus background. */
    static void darkWhenFocused(View row, int normalColor, TextView[] texts, ImageView... icons) {
        View.OnFocusChangeListener l = (v, focused) -> {
            int dark = row.getContext().getColor(R.color.on_focus);
            for (TextView t : texts) t.setTextColor(focused ? dark : (int) t.getTag());
            for (ImageView i : icons) i.setColorFilter(focused ? dark : normalColor);
        };
        for (TextView t : texts) t.setTag(t.getCurrentTextColor());
        row.setOnFocusChangeListener(l);
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static void makeFocusable(View v) {
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
    }
}

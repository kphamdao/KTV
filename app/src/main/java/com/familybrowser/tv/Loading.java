package com.familybrowser.tv;

import android.content.Context;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/** Cozy "opening..." screen, plus the thin progress line at the top of pages. */
final class Loading extends FrameLayout {
    private final FrameLayout cover;
    private final LinearLayout middle;
    private final ProgressBar line;
    private final Runnable giveUp = this::hideCover;
    private boolean leaving;                       // the cover is fading out

    Loading(Context c) {
        super(c);
        cover = new FrameLayout(c);
        cover.setBackground(new NightSky(Ui.px(c, 1.5f), false));
        cover.setVisibility(GONE);
        middle = Ui.column(c);
        middle.setGravity(Gravity.CENTER);
        cover.addView(middle, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        addView(cover);
        line = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        LayerDrawable d = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                Ui.round(c, 0x00000000, 0),
                new ClipDrawable(Ui.round(c, c.getColor(R.color.focus), 2), Gravity.START, ClipDrawable.HORIZONTAL)});
        d.setId(0, android.R.id.background);
        d.setId(1, android.R.id.progress);
        line.setProgressDrawable(d);
        line.setVisibility(GONE);
        addView(line, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(c, 4), Gravity.TOP));
    }

    /** Covers the screen until the page shows something (or 15 seconds have passed). from: see comeFrom. */
    void showCover(View picture, String name, android.graphics.RectF from) {
        showCover(picture, 96, 96, name, from);
    }

    /** The same, with a picture of this size (dp): a moment of the show, when carrying on from Continue watching. */
    void showCover(View picture, int widthDp, int heightDp, String name, android.graphics.RectF from) {
        Context c = getContext();
        middle.removeAllViews();
        middle.addView(picture, Ui.lp(Ui.px(c, widthDp), Ui.px(c, heightDp)));
        android.widget.TextView t = Ui.text(c, "Opening " + name + "…", 24, R.color.text, Ui.MEDIUM);
        t.setPadding(0, Ui.px(c, 18), 0, 0);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(Ui.px(c, 640));
        middle.addView(t, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (from != null && Ui.moves()) comeFrom(picture, t, from);
        cover.animate().cancel();
        leaving = false;
        cover.setAlpha(1);
        cover.setVisibility(VISIBLE);
        removeCallbacks(giveUp);
        postDelayed(giveUp, 15000);
    }

    /** The picture starts where its tile was on My Websites (from: on the screen, in pixels) and moves to the middle. */
    private void comeFrom(View picture, View words, android.graphics.RectF from) {
        words.setAlpha(0);
        picture.setAlpha(0);
        picture.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (picture.getViewTreeObserver().isAlive()) picture.getViewTreeObserver().removeOnPreDrawListener(this);
                int[] at = new int[2];
                picture.getLocationInWindow(at);
                float w = picture.getWidth(), h = picture.getHeight();
                if (w > 0 && h > 0) {
                    float size = Math.min(from.width() / w, from.height() / h);
                    picture.setScaleX(size);
                    picture.setScaleY(size);
                    picture.setTranslationX(from.centerX() - (at[0] + w / 2));
                    picture.setTranslationY(from.centerY() - (at[1] + h / 2));
                }
                picture.setAlpha(1);
                picture.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).setDuration(260)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
                words.animate().alpha(1).setStartDelay(120).setDuration(160);
                return true;
            }
        });
    }

    /** A moment of a show (Continue watching's picture), rounded like the cards, with a soft edge. */
    static View still(Context c, android.graphics.Bitmap frame) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageBitmap(frame);
        v.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        v.setBackground(Ui.round(c, 0xFF05070D, 12));            // (its outline: the corners and the shadow)
        android.graphics.drawable.GradientDrawable edge = Ui.round(c, 0x00000000, 12);
        edge.setStroke(Ui.px(c, 1), 0x33FFFFFF);
        v.setForeground(edge);
        v.setClipToOutline(true);
        v.setElevation(Ui.px(c, 8));
        return v;
    }

    /** It stays up for this much longer (ms): the page is loaded once more behind it. */
    void stayUp(int ms) {
        removeCallbacks(giveUp);
        postDelayed(giveUp, ms);
    }

    boolean covering() {
        return cover.getVisibility() == VISIBLE && !leaving;
    }

    void hideCover() {
        removeCallbacks(giveUp);
        if (!covering()) return;
        leaving = true;
        cover.animate().alpha(0).setDuration(200).withEndAction(() -> cover.setVisibility(GONE));
    }

    void progress(int percent) {
        line.setVisibility(percent >= 100 ? GONE : VISIBLE);
        line.setProgress(Math.max(6, percent));
    }

    void stop() {
        removeCallbacks(giveUp);
        cover.animate().cancel();
        cover.setVisibility(GONE);
        line.setVisibility(GONE);
    }
}

package com.familybrowser.tv;

import android.content.Context;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextClock;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Date;
import java.util.Locale;

/**
 * What you see while a video fills the TV, as on YouTube, Netflix and the TV's own players: at the top what is playing
 * (and on which website) with the time now and when it will end; in the middle play/pause and skipped seconds; at the
 * bottom how far it is. It comes and goes softly. Paused, it stays (the picture a little darker) until it plays again,
 * so a paused show never looks frozen; the TV's screen saver can still come over it.
 */
final class Hud extends FrameLayout {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ImageView symbol;
    private final TextView skip, time, length, title, site, ends;
    private final LinearLayout bottom, top, hints;
    private final View dim;
    private final ProgressBar bar;
    private final GradientDrawable liveDot;        // before "Live"
    private java.util.function.Consumer<Boolean> onShown;     // told when it comes and goes
    private boolean shown;
    private boolean holding;                       // paused: stays until it plays again
    private double left = -1, rate = 1;            // seconds of video left, and how fast it plays (for "Ends at")
    private final Runnable fadeSymbol = this::fadeSymbol;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            endsAt();
            handler.postDelayed(this, 30000);      // paused, the end moves on with the clock
        }
    };

    Hud(Context c) {
        super(c);
        setVisibility(GONE);
        dim = new View(c);
        dim.setBackgroundColor(0x40000000);
        dim.setVisibility(GONE);
        addView(dim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- top: what is playing, the time now and when it ends
        top = Ui.row(c);
        top.setGravity(Gravity.TOP);
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xE0000000, 0x99000000, 0x00000000}));
        top.setPadding(px(52), px(30), px(52), px(44));
        LinearLayout what = Ui.column(c);
        title = Ui.oneLine(Ui.text(c, "", 24, R.color.text, Ui.SEMIBOLD));
        title.setShadowLayer(px(4), 0, 0, 0xFF000000);
        site = Ui.oneLine(Ui.text(c, "", 15, R.color.text_dim, Ui.REGULAR));
        site.setShadowLayer(px(3), 0, 0, 0xFF000000);
        what.addView(title);
        what.addView(site);
        top.addView(what, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout when = Ui.column(c);
        when.setGravity(Gravity.END);
        TextClock now = new TextClock(c);
        now.setFormat12Hour("h:mm a");
        now.setFormat24Hour("HH:mm");
        now.setTextSize(24);
        now.setTextColor(c.getColor(R.color.text));
        now.setTypeface(Ui.font(Ui.MEDIUM));
        now.setShadowLayer(px(4), 0, 0, 0xFF000000);
        now.setGravity(Gravity.END);
        when.addView(now);
        ends = Ui.text(c, "", 15, R.color.text_dim, Ui.REGULAR);
        ends.setShadowLayer(px(3), 0, 0, 0xFF000000);
        when.addView(ends);
        LinearLayout.LayoutParams wp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wp.leftMargin = px(32);
        top.addView(when, wp);
        addView(top, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // ---- middle: play/pause, skipped seconds
        LinearLayout middle = Ui.column(c);
        middle.setGravity(Gravity.CENTER);
        symbol = Ui.icon(c, R.drawable.ic_play_arrow, 0xFFFFFFFF);
        symbol.setPadding(px(20), px(20), px(20), px(20));
        symbol.setBackground(Ui.round(c, 0xB3000000, 48));
        middle.addView(symbol, Ui.lp(px(96), px(96)));
        skip = Ui.text(c, "", 22, R.color.text, Ui.BOLD);
        skip.setShadowLayer(px(4), 0, 0, 0xFF000000);
        skip.setPadding(0, px(8), 0, 0);
        middle.addView(skip, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(middle, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // ---- bottom: how far, and the buttons
        bottom = Ui.column(c);
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF0000000, 0xC4000000, 0x00000000});
        bottom.setBackground(shade);
        bottom.setPadding(px(52), px(56), px(52), px(28));
        LinearLayout line = Ui.row(c);
        time = Ui.text(c, "", 17, R.color.text, Ui.MEDIUM);
        time.setCompoundDrawablePadding(px(8));
        liveDot = Ui.round(c, c.getColor(R.color.danger), 5);
        liveDot.setBounds(0, 0, px(10), px(10));
        length = Ui.text(c, "", 17, R.color.text_dim, Ui.MEDIUM);
        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LayerDrawable d = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                Ui.round(c, 0x4DFFFFFF, 4),
                new ClipDrawable(Ui.round(c, c.getColor(R.color.focus), 4), Gravity.START, ClipDrawable.HORIZONTAL)});
        d.setId(0, android.R.id.background);
        d.setId(1, android.R.id.progress);
        bar.setProgressDrawable(d);
        line.addView(time);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(7), 1);
        bp.setMargins(px(16), 0, px(16), 0);
        line.addView(bar, bp);
        line.addView(length);
        bottom.addView(line);
        hints = Ui.row(c);
        hints.setPadding(0, px(14), 0, 0);
        bottom.addView(hints);
        addView(bottom, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    /** Runs with true when it comes over the video, false when it starts to go. */
    void whenShown(java.util.function.Consumer<Boolean> r) {
        onShown = r;
    }

    private void tell(boolean now) {
        if (shown == now) return;
        shown = now;
        if (onShown != null) onShown.accept(now);
    }

    /** What the buttons do now: a button, what it does, the next button... */
    void setHints(String... pairs) {
        hints.removeAllViews();
        for (int i = 0; i + 1 < pairs.length; i += 2) Ui.hint(hints, pairs[i], pairs[i + 1], 14, 22);
    }

    /** What is playing ("The First Frost Episode 2") and where ("kisskh.co"). */
    void setTitle(String what, String where) {
        title.setText(what == null ? "" : what);
        site.setText(where == null ? "" : where);
        boolean any = title.length() > 0;
        title.setVisibility(any ? VISIBLE : GONE);
        site.setVisibility(site.length() > 0 ? VISIBLE : GONE);
    }

    /** Shows a symbol (0 = none) and the position for a moment (0: until hidden). */
    void show(int icon, String skipped, JSONObject state, int milliseconds) {
        boolean stay = holding && !state.optBoolean("playing");    // still paused (a skip while paused): it stays
        holding = false;
        dim.setVisibility(GONE);
        symbol.animate().cancel();
        symbol.setAlpha(1f);                           // (1f: a picture's setAlpha(1) means 1 of 255, and it was never seen)
        skip.animate().cancel();
        skip.setAlpha(1f);
        symbol.setVisibility(icon == 0 ? GONE : VISIBLE);
        if (icon != 0) symbol.setImageResource(icon);
        skip.setText(skipped);
        skip.setVisibility(skipped.isEmpty() ? GONE : VISIBLE);
        double len = state.optDouble("length", 0), now = state.optDouble("time", 0);
        // A live game shows "Live", even when its player gives a length (the few seconds it keeps: the bar went
        // "0:03 / 0:20", "0:08 / 0:25" on PPV and CrackStreams).
        boolean known = len > 0 && !state.optBoolean("live");
        bar.setVisibility(known ? VISIBLE : INVISIBLE);
        if (known) bar.setProgress((int) (1000 * now / len));
        boolean live = !known && state.optBoolean("live");
        time.setText(known ? clock(now) : live ? "Live" : "");
        time.setCompoundDrawablesRelative(live ? liveDot : null, null, null, null);
        length.setText(known ? clock(len) : "");
        // No "Ends at" for live games, or for a "video" of a few seconds (a live stream's player can say 20 s: seen
        // on CrackStreams' NFL Network): only for things that last (2 minutes or more).
        left = known && len >= 120 ? Math.max(0, len - now) : -1;
        rate = state.optDouble("rate", 1) > 0.1 ? state.optDouble("rate", 1) : 1;
        handler.removeCallbacksAndMessages(null);
        endsAt();
        appear();
        if (stay) hold();
        else if (milliseconds > 0) handler.postDelayed(this::hide, milliseconds);
    }

    /** Paused: the pause symbol for a moment, then what is playing and how far, until it plays again. */
    void paused(JSONObject state) {
        show(R.drawable.ic_pause, "", state, 0);
        hold();
    }

    private void fadeSymbol() {
        symbol.animate().alpha(0).setDuration(400);
        skip.animate().alpha(0).setDuration(400);
    }

    private void hold() {
        holding = true;
        dim.setVisibility(VISIBLE);
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(fadeSymbol, 2500);
        handler.postDelayed(tick, 30000);
    }

    /** The video plays (perhaps started by the Assistant or the website itself): no "paused" left on the screen. */
    void playing() {
        if (holding) hide();
    }

    void hide() {
        handler.removeCallbacksAndMessages(null);
        holding = false;
        if (getVisibility() != VISIBLE) return;
        tell(false);
        animate().cancel();
        animate().alpha(0).setDuration(220).withEndAction(() -> {
            setVisibility(GONE);
            dim.setVisibility(GONE);
        });
    }

    private void appear() {
        tell(true);
        animate().cancel();
        if (getVisibility() != VISIBLE) setAlpha(0);
        setVisibility(VISIBLE);
        animate().alpha(1).setDuration(150);
    }

    /** "Ends at 10:20 PM": now plus what is left of the video (at its speed). Not for live games. */
    private void endsAt() {
        if (left < 0 || left > 12 * 3600) {
            ends.setVisibility(GONE);
            return;
        }
        long at = System.currentTimeMillis() + (long) (left / rate * 1000);
        ends.setText("Ends at " + android.text.format.DateFormat.getTimeFormat(getContext()).format(new Date(at)));
        ends.setVisibility(VISIBLE);
    }

    private static String clock(double seconds) {
        int s = (int) Math.round(seconds);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private int px(float dp) {
        return Ui.px(getContext(), dp);
    }
}

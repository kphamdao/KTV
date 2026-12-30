package com.familybrowser.tv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The browser's menu bar, sliding in at the top of a page: a few big buttons, each with its name under its picture
 * (it was a row of twelve pictures, named one at a time as they were chosen). The rest is under "More".
 */
final class Bar extends Overlay {
    private final Context c;
    private final LinearLayout bar, buttons;
    private View first;
    private TextView used;                      // the name on the button pressed last

    Bar(Context context, View picture, String title, String address, Runnable onAddress) {
        super(context, 0x00000000);
        c = context;
        bar = Ui.column(c);
        // Square, edged with the site's line (the Apple TV's bar).
        bar.setBackground(new Ui.Plate(0xF7141F3A, c.getColor(R.color.line), Ui.px(c, 2), 0, 0, 0));
        bar.setClipChildren(false);
        bar.setElevation(Ui.px(c, 14));
        bar.setPadding(Ui.px(c, 48), Ui.px(c, 27), Ui.px(c, 48), Ui.px(c, 16));   // inside the TV's safe area

        LinearLayout line = Ui.row(c);
        buttons = Ui.row(c);
        line.setClipChildren(false);               // (the chosen button's hard shadow)
        buttons.setClipChildren(false);
        // address box: tells where you are, and OK lets you type another place
        LinearLayout where = Ui.row(c);
        where.setPadding(Ui.px(c, 12), 0, Ui.px(c, 16), 0);
        where.setBackground(Ui.focusable(c, 0x1FFFFFFF));
        Ui.makeFocusable(where);
        where.setOnClickListener(v -> {
            close();
            onAddress.run();
        });
        where.addView(picture, Ui.lp(Ui.px(c, 28), Ui.px(c, 28)));
        LinearLayout texts = Ui.column(c);
        texts.setPadding(Ui.px(c, 12), 0, 0, 0);
        TextView t = Ui.oneLine(Ui.text(c, title, 16, R.color.text, Ui.MEDIUM));
        TextView a = Ui.oneLine(Ui.text(c, address, 12, R.color.text_dim, Ui.REGULAR));
        t.setIncludeFontPadding(false);
        a.setIncludeFontPadding(false);
        texts.addView(t);
        texts.addView(a);
        where.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Ui.darkWhenFocused(where, 0, new TextView[]{t, a});
        where.setContentDescription("Search or type an address");

        line.addView(buttons);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, Ui.px(c, HEIGHT), 1);
        wp.leftMargin = Ui.px(c, 10);
        line.addView(where, wp);
        bar.addView(line);
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    private static final int HEIGHT = 58;          // dp

    /** Adds a button. It closes the bar unless keepOpen. */
    Bar button(int icon, String name, boolean enabled, boolean keepOpen, Runnable action) {
        return button(icon, name, name, enabled, keepOpen, action);
    }

    /** name: under its picture, short; description: in full, for TalkBack. */
    Bar button(int icon, String name, String description, boolean enabled, boolean keepOpen, Runnable action) {
        LinearLayout v = Ui.column(c);
        v.setGravity(Gravity.CENTER);
        v.setMinimumWidth(Ui.px(c, 76));
        v.setPadding(Ui.px(c, 12), Ui.px(c, 2), Ui.px(c, 12), 0);
        ImageView picture = Ui.icon(c, icon, c.getColor(R.color.text));
        v.addView(picture, Ui.lp(Ui.px(c, 24), Ui.px(c, 24)));
        TextView t = Ui.oneLine(Ui.text(c, name, 13, R.color.text, Ui.MEDIUM));
        t.setIncludeFontPadding(false);
        t.setPadding(0, Ui.px(c, 5), 0, 0);
        v.addView(t, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        v.setBackground(Ui.focusable(c, 0x00000000));
        v.setContentDescription(description);
        v.setAlpha(enabled ? 1f : 0.35f);
        Ui.makeFocusable(v);
        v.setFocusable(enabled);
        v.setOnClickListener(x -> {
            used = t;
            if (!keepOpen) close();
            action.run();
        });
        Ui.darkWhenFocused(v, c.getColor(R.color.text), new TextView[]{t}, picture);
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.px(c, HEIGHT));
        lp.rightMargin = Ui.px(c, 4);
        buttons.addView(v, lp);
        if (first == null && enabled) first = v;
        return this;
    }

    /** The button pressed last says something else now ("Speed 1.5x"). */
    void label(String text) {
        if (used != null) used.setText(text);
    }

    /** Puts the focus on the button just added. */
    Bar startHere() {
        first = buttons.getChildAt(buttons.getChildCount() - 1);
        return this;
    }

    @Override
    View firstFocus() {
        return first;
    }

    @Override
    boolean onArrow(int arrow) {
        if (arrow == Pointer.DOWN) {
            close();                    // Down returns to the page
            return true;
        }
        return arrow == Pointer.UP;
    }

    @Override
    void leave(Runnable gone) {
        fadeAway(bar, 0, -Ui.px(c, 60), gone);
    }

    @Override
    void onShown() {
        bar.setTranslationY(-Ui.px(c, 70));
        bar.animate().translationY(0).setDuration(180).setInterpolator(new DecelerateInterpolator());
    }
}

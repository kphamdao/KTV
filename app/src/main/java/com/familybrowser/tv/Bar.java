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

/** The browser's menu bar, sliding in at the top of a page. */
final class Bar extends Overlay {
    private final Context c;
    private final LinearLayout bar, buttons;
    private final TextView label;
    private View first;

    Bar(Context context, View picture, String title, String address, Runnable onAddress) {
        super(context, 0x00000000);
        c = context;
        bar = Ui.column(c);
        // Square, edged with the site's line (the Apple TV's bar).
        bar.setBackground(new Ui.Plate(0xF7141F3A, c.getColor(R.color.line), Ui.px(c, 2), 0, 0, 0));
        bar.setClipChildren(false);
        bar.setElevation(Ui.px(c, 14));
        bar.setPadding(Ui.px(c, 48), Ui.px(c, 27), Ui.px(c, 48), Ui.px(c, 10));   // inside the TV's safe area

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
        View.OnFocusChangeListener colors = where.getOnFocusChangeListener();
        where.setOnFocusChangeListener((v, f) -> {
            colors.onFocusChange(v, f);
            if (f) label("Search or type an address");
        });

        label = Ui.text(c, "", 15, R.color.text_dim, Ui.MEDIUM);
        label.setPadding(Ui.px(c, 8), Ui.px(c, 6), 0, 0);
        line.addView(buttons);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, Ui.px(c, 48), 1);
        wp.leftMargin = Ui.px(c, 10);
        line.addView(where, wp);
        bar.addView(line);
        bar.addView(label);
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    /** Adds a button. It closes the bar unless keepOpen. */
    Bar button(int icon, String text, boolean enabled, boolean keepOpen, Runnable action) {
        ImageView v = Ui.icon(c, icon, c.getColor(R.color.text));
        v.setPadding(Ui.px(c, 11), Ui.px(c, 11), Ui.px(c, 11), Ui.px(c, 11));
        v.setBackground(Ui.focusable(c, 0x00000000));
        v.setContentDescription(text);
        v.setAlpha(enabled ? 1f : 0.35f);
        Ui.makeFocusable(v);
        v.setFocusable(enabled);
        v.setOnClickListener(x -> {
            if (!keepOpen) close();
            action.run();
        });
        v.setOnFocusChangeListener((x, f) -> {
            v.setColorFilter(c.getColor(f ? R.color.on_focus : R.color.text));
            if (f) label(text);
        });
        LinearLayout.LayoutParams lp = Ui.lp(Ui.px(c, 48), Ui.px(c, 48));
        lp.rightMargin = Ui.px(c, 4);
        buttons.addView(v, lp);
        if (first == null && enabled) first = v;
        return this;
    }

    void label(String text) {
        label.setText(text);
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
    void onShown() {
        bar.setTranslationY(-Ui.px(c, 70));
        bar.animate().translationY(0).setDuration(180).setInterpolator(new DecelerateInterpolator());
    }
}

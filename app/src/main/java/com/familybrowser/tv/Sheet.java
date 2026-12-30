package com.familybrowser.tv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A panel that slides in from the right with a list of choices. */
final class Sheet extends Overlay {
    private final Context c;
    private final LinearLayout panel, list, hints;
    private boolean settings;                  // has a setting (OK changes it) rather than only choices
    private View first;
    private boolean reachedChoice;
    private Runnable onDismiss, onClose;

    Sheet(Context context, View picture, String title, String subtitle) {
        super(context, 0x99000000);
        c = context;
        panel = Ui.column(c);
        // Square, edged with the site's line (the Apple TV's SheetViewController).
        panel.setBackground(new Ui.Plate(c.getColor(R.color.panel), c.getColor(R.color.line), Ui.px(c, 2), 0, 0, 0));
        panel.setPadding(Ui.px(c, 24), Ui.px(c, 26), Ui.px(c, 36), Ui.px(c, 18));
        panel.setElevation(Ui.px(c, 16));

        LinearLayout head = Ui.row(c);
        if (picture != null) {
            LinearLayout.LayoutParams pp = Ui.lp(Ui.px(c, 48), Ui.px(c, 48));
            pp.rightMargin = Ui.px(c, 14);
            head.addView(picture, pp);
        }
        LinearLayout texts = Ui.column(c);
        TextView t = Ui.heading(c, title, 24);
        t.setMaxLines(2);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = Ui.text(c, subtitle, 15, R.color.text_dim, Ui.REGULAR);
            s.setMaxLines(7);
            s.setLineSpacing(0, 1.15f);
            texts.addView(s);
        }
        head.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.setPadding(Ui.px(c, 8), 0, 0, Ui.px(c, 12));
        panel.addView(head);

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setVerticalFadingEdgeEnabled(true);     // a longer list fades out where it goes on
        scroll.setFadingEdgeLength(Ui.px(c, 36));
        list = Ui.column(c);
        list.setClipChildren(false);               // (the chosen row's hard shadow)
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        hints = Ui.row(c);
        hints.setPadding(Ui.px(c, 8), Ui.px(c, 10), 0, 0);
        panel.addView(hints);

        root.addView(panel, new FrameLayout.LayoutParams(Ui.px(c, 420),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
    }

    /** A choice that closes the panel. */
    Sheet choice(int icon, String label, Runnable action) {
        return row(icon, label, null, false, v -> {
            reachedChoice = true;
            close();
            action.run();
        });
    }

    /** A choice in warning color. */
    Sheet danger(int icon, String label, Runnable action) {
        return row(icon, label, null, true, v -> {
            reachedChoice = true;
            close();
            action.run();
        });
    }

    interface Value {
        String get();
    }

    /** A setting: OK changes it and the panel stays open. */
    Sheet setting(int icon, String label, Value value, Runnable change) {
        settings = true;
        return row(icon, label, value.get(), false, v -> {
            change.run();
            LinearLayout row = (LinearLayout) v;
            ((TextView) row.getChildAt(row.getChildCount() - 1)).setText(value.get());   // value is last
        });
    }

    /** A choice that opens another panel on top. */
    Sheet more(int icon, String label, Runnable action) {
        return row(icon, label, "›", false, v -> action.run());
    }

    /** Closes it as if a choice was made (nothing of ifDismissed runs). */
    void closeQuietly() {
        reachedChoice = true;
        close();
    }

    /** Runs however the panel closes. */
    Sheet whenClosed(Runnable action) {
        onClose = action;
        return this;
    }

    /** Runs if the panel is closed without choosing anything. */
    Sheet ifDismissed(Runnable action) {
        onDismiss = action;
        return this;
    }

    private Sheet row(int icon, String label, String value, boolean danger, View.OnClickListener click) {
        LinearLayout row = Ui.row(c);
        row.setPadding(Ui.px(c, 16), 0, Ui.px(c, 16), 0);
        row.setBackground(Ui.focusable(c, 0x00000000));
        Ui.makeFocusable(row);
        row.setOnClickListener(click);
        int color = c.getColor(danger ? R.color.danger : R.color.text);
        ImageView i = Ui.icon(c, icon, color);
        row.addView(i, Ui.lp(Ui.px(c, 24), Ui.px(c, 24)));
        TextView t = Ui.oneLine(Ui.text(c, label, label.length() > 24 ? 17 : 19, danger ? R.color.danger : R.color.text, Ui.MEDIUM));
        t.setPadding(Ui.px(c, 16), 0, Ui.px(c, 8), 0);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (value != null) {
            TextView v = Ui.text(c, value, 17, R.color.text_dim, Ui.REGULAR);
            row.addView(v);
            Ui.darkWhenFocused(row, color, new TextView[]{t, v}, i);
        } else {
            Ui.darkWhenFocused(row, color, new TextView[]{t}, i);
        }
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(c, 54));
        lp.rightMargin = Ui.px(c, 4);             // room for the chosen row's hard shadow
        lp.bottomMargin = Ui.px(c, 5);
        list.addView(row, lp);
        if (first == null) first = row;
        return this;
    }

    @Override
    View firstFocus() {
        return first;
    }

    /** Left goes back out of it (it came in from the right), as in the TV's own settings. */
    @Override
    boolean onArrow(int arrow) {
        if (arrow == Pointer.LEFT) close();
        return arrow == Pointer.LEFT || arrow == Pointer.RIGHT;
    }

    @Override
    void onShown() {
        if (hints.getChildCount() == 0) {         // what the buttons do, at the bottom (as on the Apple TV)
            hint("OK", settings ? "Change" : "Choose");
            hint("Back", "Close");
        }
        panel.setTranslationX(Ui.px(c, 90));
        panel.animate().translationX(0).setDuration(200).setInterpolator(new DecelerateInterpolator());
    }

    private void hint(String key, String meaning) {
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (hints.getChildCount() > 0) lp.leftMargin = Ui.px(c, 22);
        hints.addView(Ui.keyCap(c, key), lp);
        TextView t = Ui.text(c, meaning, 14, R.color.text_dim, Ui.REGULAR);
        t.setPadding(Ui.px(c, 8), 0, 0, 0);
        hints.addView(t);
    }

    @Override
    void leave(Runnable gone) {
        fadeAway(panel, Ui.px(c, 70), 0, gone);
    }

    @Override
    void onClosed() {
        if (onClose != null) onClose.run();
        if (!reachedChoice && onDismiss != null) onDismiss.run();
    }
}

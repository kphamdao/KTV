package com.familybrowser.tv;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Short messages at the bottom of the screen: like a toast, but big and readable from the couch. */
final class Toaster extends FrameLayout {
    private final LinearLayout pill, badge;
    private final TextView text, badgeText;
    private final Runnable hide = this::hide;
    private final Runnable hideBadge = this::fadeBadge;

    Toaster(Context c) {
        super(c);
        pill = Ui.row(c);
        pill.setBackground(new Ui.Plate(0xF5141F3A, c.getColor(R.color.line), Ui.px(c, 1), Ui.px(c, 14), 0, 0));
        pill.setPadding(Ui.px(c, 26), Ui.px(c, 13), Ui.px(c, 26), Ui.px(c, 14));
        text = Ui.text(c, "", 19, R.color.text, Ui.MEDIUM);
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(0, 1.15f);
        text.setMaxWidth(Ui.px(c, 640));               // (long ones break into two lines the eye can follow)
        pill.addView(text);
        pill.setVisibility(GONE);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(Ui.px(c, 40), 0, Ui.px(c, 40), Ui.px(c, 34));
        addView(pill, lp);

        // The quiet one: a small shield in the top corner, inside the TV's safe margins.
        badge = Ui.row(c);
        badge.setBackground(new Ui.Plate(0xE0141F3A, c.getColor(R.color.line), Ui.px(c, 1), Ui.px(c, Ui.CORNER), 0, 0));
        badge.setPadding(Ui.px(c, 12), Ui.px(c, 7), Ui.px(c, 16), Ui.px(c, 8));
        badge.addView(Ui.icon(c, R.drawable.ic_shield, c.getColor(R.color.focus)), Ui.lp(Ui.px(c, 20), Ui.px(c, 20)));
        badgeText = Ui.text(c, "", 16, R.color.text_dim, Ui.MEDIUM);
        badgeText.setPadding(Ui.px(c, 8), 0, 0, 0);
        badge.addView(badgeText);
        badge.setVisibility(GONE);
        LayoutParams bp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        bp.setMargins(0, Ui.px(c, 30), Ui.px(c, 52), 0);
        addView(badge, bp);
        setClickable(false);
    }

    /**
     * A quiet note that something was blocked: it fades in at the top corner for two seconds.
     * For things the viewer doesn't need to act on.
     */
    void note(String message) {
        badgeText.setText(message);
        removeCallbacks(hideBadge);
        badge.animate().cancel();
        if (badge.getVisibility() != VISIBLE) {
            badge.setAlpha(0);
            badge.setVisibility(VISIBLE);
        }
        badge.animate().alpha(1).setDuration(150).start();
        postDelayed(hideBadge, 2000);
    }

    private void fadeBadge() {
        badge.animate().alpha(0).setDuration(300).withEndAction(() -> badge.setVisibility(GONE)).start();
    }

    /** Video fills the screen: nothing in the corner over it. */
    void hideNote() {
        removeCallbacks(hideBadge);
        badge.animate().cancel();
        badge.setVisibility(GONE);
    }

    void show(String message, int milliseconds) {
        text.setText(message);
        pill.animate().cancel();
        pill.setAlpha(1);
        pill.setVisibility(VISIBLE);
        removeCallbacks(hide);
        postDelayed(hide, milliseconds);
    }

    void hide() {
        removeCallbacks(hide);
        pill.setVisibility(GONE);
    }
}

package com.familybrowser.tv;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.Function;

/** Full-screen typing: one big text box at the top, the TV keyboard below. */
final class Entry extends Overlay {
    static final int NAME = 0, ADDRESS = 1, SEARCH = 2, USER = 3, PASSWORD = 4, TEXT = 5;

    private final Context c;
    private final EditText edit;
    private final LinearLayout box, chips;
    private final TextView error, ok;
    private final ImageView icon;
    private final Function<String, String> check;      // returns an error to show, or null
    private final Consumer<String> onOk;
    private Runnable onCancel;
    private boolean done;

    Entry(Context context, int kind, String title, String subtitle, String hint, String initial,
          String okLabel, Function<String, String> check, Consumer<String> onOk) {
        super(context, 0xFA0C1324);
        c = context;
        this.check = check;
        this.onOk = onOk;

        LinearLayout col = Ui.column(c);
        col.setClipChildren(false);                    // (the box's and the buttons' hard shadows)
        col.setPadding(Ui.px(c, 110), Ui.px(c, 30), Ui.px(c, 110), 0);
        col.addView(Ui.heading(c, title, 30));
        if (subtitle != null) {
            TextView s = Ui.text(c, subtitle, 16, R.color.text_dim, Ui.REGULAR);
            s.setPadding(0, Ui.px(c, 2), 0, 0);
            col.addView(s);
        }

        box = Ui.row(c);
        box.setPadding(Ui.px(c, 20), 0, Ui.px(c, 12), 0);
        int[] icons = {R.drawable.ic_edit, R.drawable.ic_language, R.drawable.ic_search,
                R.drawable.ic_person, R.drawable.ic_key, R.drawable.ic_edit};
        icon = Ui.icon(c, icons[kind], c.getColor(R.color.focus));
        box.addView(icon, Ui.lp(Ui.px(c, 26), Ui.px(c, 26)));
        edit = new EditText(c);
        edit.setBackground(null);
        edit.setSingleLine(true);
        edit.setTextSize(24);
        edit.setTextColor(c.getColor(R.color.text));
        edit.setHintTextColor(0x80F7ECD9);
        edit.setHint(hint);
        edit.setPadding(Ui.px(c, 14), 0, Ui.px(c, 8), 0);
        setKind(kind, false);
        edit.setImeOptions((kind == SEARCH ? EditorInfo.IME_ACTION_GO : EditorInfo.IME_ACTION_DONE)
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setText(initial);
        edit.setSelection(edit.length());
        box.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout.LayoutParams bp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(c, 62));
        bp.topMargin = Ui.px(c, 16);
        col.addView(box, bp);

        error = Ui.text(c, "", 16, R.color.danger, Ui.MEDIUM);
        error.setPadding(Ui.px(c, 20), Ui.px(c, 6), 0, 0);
        error.setVisibility(View.GONE);
        col.addView(error);

        LinearLayout bottom = Ui.row(c);
        chips = Ui.row(c);
        bottom.setClipChildren(false);                 // (a chosen button's hard shadow)
        chips.setClipChildren(false);
        bottom.addView(chips, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bottom.addView(button("Cancel", v -> close()));
        ok = button(okLabel, v -> accept());
        bottom.addView(ok);
        LinearLayout.LayoutParams op = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        op.topMargin = Ui.px(c, 14);
        col.addView(bottom, op);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        ok.setId(View.generateViewId());
        edit.setId(View.generateViewId());
        edit.setNextFocusDownId(ok.getId());               // Down goes to Next/Save, not Cancel
        edit.setOnFocusChangeListener((v, f) -> paint(f));
        edit.setOnClickListener(v -> showKeyboard());      // OK on the text box brings the keyboard back
        edit.setOnEditorActionListener((v, action, event) -> {
            // event is null for the keyboard's own Done key.
            if (event == null || (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)) accept();
            return true;
        });
        paint(true);
    }

    private void setKind(int kind, boolean showPassword) {
        int t = InputType.TYPE_CLASS_TEXT;
        switch (kind) {
            case NAME: t |= InputType.TYPE_TEXT_FLAG_CAP_WORDS; break;
            case ADDRESS: case SEARCH: t |= InputType.TYPE_TEXT_VARIATION_URI; break;
            case USER: t |= InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; break;
            case PASSWORD: t |= showPassword ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD; break;
            default: break;
        }
        edit.setInputType(t);
        edit.setTypeface(Ui.font(Ui.MEDIUM));              // setInputType changes the font for passwords
        if (kind == PASSWORD && getChip("Show") == null && chips != null && chips.getChildCount() == 0) addShow();
    }

    private View getChip(String label) {
        if (chips == null) return null;
        for (int i = 0; i < chips.getChildCount(); i++) {
            if (label.contentEquals(((TextView) chips.getChildAt(i)).getText())) return chips.getChildAt(i);
        }
        return null;
    }

    private void addShow() {
        chip("Show", () -> {
            TextView v = (TextView) chips.getChildAt(0);
            boolean show = "Show".contentEquals(v.getText());
            v.setText(show ? "Hide" : "Show");
            int at = edit.getSelectionEnd();
            setKind(PASSWORD, show);
            edit.setSelection(Math.min(at, edit.length()));
        });
    }

    /** A quick choice under the text box. */
    Entry chip(String label, Runnable action) {
        TextView v = button(label, x -> action.run());
        v.setTextSize(16);
        v.setPadding(Ui.px(c, 16), Ui.px(c, 8), Ui.px(c, 16), Ui.px(c, 8));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        lp.leftMargin = 0;
        lp.rightMargin = Ui.px(c, 8);
        chips.addView(v, lp);
        return this;
    }

    Entry ifCancelled(Runnable action) {
        onCancel = action;
        return this;
    }

    String text() {
        return edit.getText().toString().trim();
    }

    void setText(String text) {
        edit.setText(text);
        edit.setSelection(edit.length());
        edit.requestFocus();
    }

    /** Accepts a value without typing (used by quick choices). */
    void acceptNow(String text) {
        edit.setText(text);
        accept();
    }

    private TextView button(String label, View.OnClickListener click) {
        TextView v = Ui.oneLine(Ui.text(c, label, 18, R.color.text, Ui.MEDIUM));
        v.setPadding(Ui.px(c, 24), Ui.px(c, 9), Ui.px(c, 24), Ui.px(c, 10));
        v.setBackground(Ui.focusable(c, 0x24FFFFFF));
        Ui.makeFocusable(v);
        v.setOnClickListener(click);
        Ui.darkWhenFocused(v, 0, new TextView[]{v});
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    private void paint(boolean focused) {
        // The site's way: a field edged with its line; chosen, the yellow edge on a hard blue shadow.
        box.setBackground(new Ui.Plate(c.getColor(R.color.field), c.getColor(focused ? R.color.focus : R.color.line),
                Ui.px(c, focused ? 3 : 1), Ui.px(c, 8), c.getColor(focused ? R.color.blue : R.color.ink), Ui.px(c, 4)));
    }

    private void accept() {
        if (done) return;
        String text = text();
        String problem = check == null ? null : check.apply(text);
        if (problem != null) {
            error.setText(problem);
            error.setVisibility(View.VISIBLE);
            edit.requestFocus();
            showKeyboard();
            return;
        }
        done = true;
        close();
        onOk.accept(text);
    }

    private void showKeyboard() {
        InputMethodManager imm = c.getSystemService(InputMethodManager.class);
        if (edit.hasFocus()) imm.showSoftInput(edit, 0);
    }

    @Override
    View firstFocus() {
        return edit;
    }

    /**
     * Up in a one-line text box jumps the typing position to the very start, so a long address
     * scrolls back to its beginning and looks as if it was reset (and new letters land in front).
     * The keyboard passes Up on to the box when you go past its top row. Keep the position at the end.
     */
    @Override
    boolean onKey(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_UP || !edit.hasFocus()) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) edit.setSelection(edit.length());
        return true;
    }

    @Override
    void onShown() {
        edit.postDelayed(this::showKeyboard, 250);
    }

    @Override
    void leave(Runnable gone) {
        fadeAway(root, 0, 0, gone);
    }

    @Override
    void onClosed() {
        InputMethodManager imm = c.getSystemService(InputMethodManager.class);
        imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
        if (!done && onCancel != null) onCancel.run();
    }
}

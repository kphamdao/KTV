package com.familybrowser.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The "My Websites" start screen: builds the tiles and moves the yellow outline. The same look as the Apple TV's
 * (KTV 1.9): the app's little TV at the top left, the search box, settings and the clock; under them each site as a
 * card that is its icon, with its name and address below; the chosen card grows, with a yellow edge on the site's
 * hard blue shadow.
 */
final class HomeScreen {
    interface Listener {
        /** Something was clicked by TalkBack or a real mouse. */
        void onClicked();
    }

    /** Which section of My Websites a site is in (its heading; "" for the viewer's own), and their order. */
    interface Sections {
        String of(Site site);

        List<String> order();
    }

    private static final int COLUMNS = 4;                          // Continue watching's
    private int columns = COLUMNS;                                 // My Websites': five when that shows them all in one row
    private static final float CARD = 0.58f;                       // a card's height, as a part of its width
    private static final float CHOSEN = 1.05f;                     // the chosen card is this much bigger
    private static final int GLOW = 14;                            // dp: room for the chosen card's glow at the sides
    private static final float CORNER = 9;                         // dp: softly rounded
    private static final int[] COLORS = {
            0xFFD46A5F, 0xFF9B6BB5, 0xFF5A8FC7, 0xFF4FA394,
            0xFF6FA35F, 0xFFD08A4E, 0xFFB5786B, 0xFFC76A94};

    /** Where the outline is: on a tile, or on the search box / settings button above them. */
    static final int TILES = 0, SEARCH = 1, SETTINGS = 2;

    final LinearLayout view;
    private final Context c;
    private final Icons icons;
    private final Listener listener;
    private final TextView welcome;
    private final LinearLayout search, hints, grid;
    private final FrameLayout settings;
    private final ScrollView scroll;
    private final List<View> tiles = new ArrayList<>();
    private List<Site> sites = new ArrayList<>();
    private List<Watched.Entry> watched = new ArrayList<>();      // "Continue watching": the first tiles
    private final List<List<Integer>> rows = new ArrayList<>();    // tile numbers, row by row (for the arrows)
    private final List<View> siteRows = new ArrayList<>();         // the rows with websites in them
    private int below;                                             // out of view further down: 2: some of those, 1: only "Add a website"
    private Sections sections;
    private int selected, area = TILES;                            // selected: a number in tiles
    private int scrolledTo;                                        // where the list is (or is on its way to)
    private Frames frames;                                         // Continue watching's pictures of the shows
    private int framesShown = -1;                                  // the frames' version the tiles were built with

    HomeScreen(Context context, Icons icons, Listener listener) {
        c = context;
        this.icons = icons;
        this.listener = listener;

        view = Ui.column(c);
        NightSky night = new NightSky(Ui.px(c, 1.5f), true);
        night.keepTo((x, y) -> !covered(view, x, y, px(12)));
        view.setBackground(night);
        // The outer space keeps everything away from the TV's cut-off edges.
        view.setPadding(px(48), px(27), px(48), px(27));    // the TV's safe area: 5% of the screen
        view.setClipChildren(false);
        view.setClipToPadding(false);

        // ---- top line: the app's little TV (no words), search box, settings, clock
        LinearLayout top = Ui.row(c);
        top.setClipChildren(false);
        ImageView mark = new ImageView(c);
        mark.setImageResource(R.drawable.mark);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mark.setContentDescription("KTV");
        LinearLayout.LayoutParams mp = Ui.lp(px(62), px(38));
        mp.rightMargin = px(12);
        top.addView(mark, mp);

        search = Ui.row(c);
        search.setPadding(px(18), 0, px(18), 0);
        search.addView(Ui.icon(c, R.drawable.ic_search, c.getColor(R.color.text_dim)), Ui.lp(px(20), px(20)));
        TextView hint = Ui.oneLine(Ui.text(c, "Search or enter a web address", 17, R.color.text_dim, Ui.REGULAR));
        hint.setPadding(px(12), 0, 0, 0);
        search.addView(hint);
        clickable(search, "Search or enter a web address", () -> {
            area = SEARCH;
            listener.onClicked();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, px(48), 1);
        sp.setMargins(px(0), 0, px(12), 0);
        top.addView(search, sp);

        settings = new FrameLayout(c);
        ImageView gear = Ui.icon(c, R.drawable.ic_settings, c.getColor(R.color.text));
        settings.addView(gear, new FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER));
        clickable(settings, "Settings", () -> {
            area = SETTINGS;
            listener.onClicked();
        });
        top.addView(settings, Ui.lp(px(48), px(48)));

        LinearLayout clock = Ui.column(c);
        clock.setGravity(Gravity.END);
        clock.addView(clock("h:mm a", "HH:mm", 27, R.color.text, Ui.MEDIUM));
        clock.addView(clock("EEEE, MMMM d", "EEEE, MMMM d", 14, R.color.text_dim, Ui.REGULAR));
        top.addView(clock, Ui.lp(px(190), ViewGroup.LayoutParams.WRAP_CONTENT));
        view.addView(top);

        // ---- tiles
        FrameLayout middle = new FrameLayout(c);
        scroll = new ScrollView(c) {                   // (it clips: rows scrolled away stay out of the hints)
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                return 0;       // not by itself when a tile gets the focus (room for its fading edge): paint scrolls
            }
        };
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        grid = Ui.column(c);
        grid.setClipChildren(false);
        grid.setPadding(px(6 + GLOW), px(8), px(10 + GLOW), px(18));     // room for the enlarged card and its glow
        scroll.addView(grid);
        // As soon as the rows have their places (at the start, or when they change), not only at the next press.
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> noStrips(false));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        mlp.topMargin = px(11);
        // A little wider than the tiles, both ways: the list clips at its edges, and cut the first tile's glow there.
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        slp.setMargins(-px(GLOW), 0, -px(GLOW), 0);
        // (it does clip: a row scrolled away must not lie over the search box)
        middle.addView(scroll, slp);
        welcome = Ui.text(c, "Add your favorite websites.\nThey'll show up here.", 22, R.color.text_dim, Ui.REGULAR);
        welcome.setLineSpacing(0, 1.3f);
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wp.leftMargin = px(252);
        wp.topMargin = px(62);
        middle.addView(welcome, wp);
        view.addView(middle, mlp);

        // ---- what the buttons do
        hints = Ui.row(c);
        hints.setGravity(Gravity.CENTER);
        view.addView(hints, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, px(30)));
    }

    /** Is there something of the start screen at x, y (a card, words, a button), or within this margin of it? */
    private static boolean covered(ViewGroup in, float x, float y, float margin) {
        x += in.getScrollX();
        y += in.getScrollY();
        for (int i = 0; i < in.getChildCount(); i++) {
            View v = in.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f) continue;
            float vx = x - v.getLeft(), vy = y - v.getTop();
            if (vx < -margin || vy < -margin || vx > v.getWidth() + margin || vy > v.getHeight() + margin) continue;
            if (v instanceof TextView) {
                TextView t = (TextView) v;             // a heading is as wide as the screen, its words aren't
                boolean fromLeft = (t.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.LEFT
                        || (t.getGravity() & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) == Gravity.START;
                float words = t.getPaddingLeft() + t.getPaint().measureText(t.getText().toString());
                if (fromLeft && vx > words + margin) continue;
                return true;
            }
            if (v.getBackground() != null || v instanceof ImageView) return true;
            if (v instanceof ViewGroup && covered((ViewGroup) v, vx, vy, margin)) return true;
        }
        return false;
    }

    private TextClock clock(String h12, String h24, float sp, int color, int weight) {
        TextClock t = new TextClock(c);
        t.setFormat12Hour(h12);
        t.setFormat24Hour(h24);
        t.setTextSize(sp);
        t.setTextColor(c.getColor(color));
        t.setTypeface(Ui.font(weight));
        t.setIncludeFontPadding(false);
        t.setPadding(0, 0, 0, px(2));
        t.setGravity(Gravity.END);
        return t;
    }

    private void clickable(View v, String description, Runnable action) {
        Ui.makeFocusable(v);
        v.setContentDescription(description);
        v.setOnClickListener(x -> action.run());
    }

    void setSections(Sections s) {
        sections = s;
    }

    /** Runs whenever another tile gets the outline (or the tiles change). */
    void whenChosen(Runnable r) {
        chosen = r;
    }

    private Runnable chosen;

    /** Back from a website: it comes up softly instead of all at once. */
    void arrive() {
        if (!Ui.moves()) return;
        for (int i = 0; i < view.getChildCount(); i++) {
            View v = view.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(px(8));
            v.animate().alpha(1).translationY(0).setDuration(190).setInterpolator(new DecelerateInterpolator());
        }
    }

    /** OK goes down on what has the outline (it gives a little, at once), or comes up again. */
    void press(boolean down) {
        if (area != TILES) {
            (area == SEARCH ? search : settings).animate().scaleX(down ? 0.98f : 1).scaleY(down ? 0.96f : 1).setDuration(down ? 60 : 120);
            return;
        }
        if (selected >= tiles.size()) return;
        float size = down ? 0.99f : CHOSEN;
        ((Parts) tiles.get(selected).getTag()).card.animate().scaleX(size).scaleY(size).setDuration(down ? 60 : 120)
                .setInterpolator(new DecelerateInterpolator());
    }

    /** The address of the chosen site or show, or null (Add a website, the search box...). */
    String chosenUrl() {
        if (area != TILES) return null;
        if (selected < watched.size()) return watched.get(selected).url;
        return selected() < sites.size() ? sites.get(selected()).url : null;
    }

    /** Where the chosen tile's card is on the screen (pixels), or null: "Opening…" starts from there. */
    android.graphics.RectF card() {
        if (area != TILES || selected >= tiles.size() || !view.isShown()) return null;
        View card = ((Parts) tiles.get(selected).getTag()).card;
        if (card.getWidth() == 0) return null;
        int[] at = new int[2];
        card.getLocationInWindow(at);
        return new android.graphics.RectF(at[0], at[1], at[0] + card.getWidth() * card.getScaleX(), at[1] + card.getHeight() * card.getScaleY());
    }

    /** Called when the start screen becomes visible again. */
    void refresh() {
        view.getBackground().invalidateSelf();
        paint(false);
    }

    int area() {
        return area;
    }

    /** Position of the outlined site. Equal to the number of sites for "+ Add a website"; below 0 on Continue watching. */
    int selected() {
        return selected - watched.size();
    }

    /** The Continue watching tile with the outline, or null. */
    Watched.Entry selectedWatched() {
        return area == TILES && selected < watched.size() ? watched.get(selected) : null;
    }

    /** The Continue watching row changed: rebuild. Something just watched gets the outline. */
    /** Where Continue watching finds a picture of each show (a moment of it, taken while it played). */
    void setFrames(Frames f) {
        frames = f;
    }

    void setWatched(List<Watched.Entry> list) {
        if (same(list, watched) && (frames == null || frames.version() == framesShown)) return;
        boolean fresh = !list.isEmpty() && (watched.isEmpty() || !list.get(0).url.equals(watched.get(0).url));
        int site = selected();
        watched = list;
        show(sites, site);
        if (fresh) selectTile(0);
    }

    private static boolean same(List<Watched.Entry> a, List<Watched.Entry> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Watched.Entry x = a.get(i), y = b.get(i);
            if (!x.url.equals(y.url) || !x.title.equals(y.title) || !x.left().equals(y.left())) return false;
        }
        return true;
    }

    /** Rebuilds all tiles and puts the outline on the given one. */
    void show(List<Site> newSites, int select) {
        sites = newSites;
        grid.removeAllViews();
        tiles.clear();
        rows.clear();
        siteRows.clear();
        welcome.setVisibility(sites.isEmpty() && watched.isEmpty() ? View.VISIBLE : View.GONE);
        // Room above for the enlarged first row, unless a heading comes first: two rows with their headings fit the
        // screen that way, with nothing to scroll (see paint).
        grid.setPadding(grid.getPaddingLeft(), px(8), grid.getPaddingRight(), grid.getPaddingBottom());
        grid.setMinimumHeight(0);
        framesShown = frames == null ? -1 : frames.version();
        // "Continue watching": the videos last watched, one click from carrying on (as on Google TV).
        if (!watched.isEmpty()) {
            grid.addView(section("Continue watching", false));
            LinearLayout row = newRow();
            List<Integer> numbers = new ArrayList<>();
            for (Watched.Entry e : watched) {
                numbers.add(tiles.size());
                View t = continueTile(e);
                tiles.add(t);
                row.addView(t, cell());
            }
            for (int i = watched.size(); i % COLUMNS != 0; i++) row.addView(new View(c), cell());
            rows.add(numbers);
        }
        // Each section's sites under its heading, then the viewer's own with "Add a website". (Tiles are numbered as the
        // sites are, whatever section they stand in: only the rows know that.)
        java.util.Map<String, List<Integer>> groups = new java.util.LinkedHashMap<>();
        if (sections != null) for (String name : sections.order()) groups.put(name, new ArrayList<>());
        List<Integer> own = new ArrayList<>();
        for (Site site : sites) {
            String name = sections == null ? "" : sections.of(site);
            List<Integer> group = name.isEmpty() ? own : groups.get(name);
            if (group == null) groups.put(name, group = new ArrayList<>());        // (not on the list any more)
            group.add(tiles.size());
            tiles.add(tile(site));
        }
        groups.values().removeIf(List::isEmpty);
        columns = five(own.size());
        for (List<Integer> group : groups.values()) columns = Math.max(columns, five(group.size()));
        for (java.util.Map.Entry<String, List<Integer>> g : groups.entrySet()) {
            grid.addView(section(g.getKey(), grid.getChildCount() > 0));
            addRows(g.getValue());
        }
        if (!groups.isEmpty()) grid.addView(section("Added by you", true));
        else if (!watched.isEmpty()) grid.addView(section("My Websites", true));
        own.add(tiles.size());
        tiles.add(addTile());
        addRows(own);
        if (!groups.isEmpty() || !watched.isEmpty()) grid.setPadding(grid.getPaddingLeft(), 0, grid.getPaddingRight(), grid.getPaddingBottom());
        select(select);
    }

    /** Tiles in a row: four, or five when that shows them all in one row, or saves rows when there are many. */
    private static int five(int sites) {
        return sites == 5 || sites > 8 ? 5 : COLUMNS;
    }

    /** These tiles, in rows (the last one filled up with empty cells, so its tiles are as big as the others). */
    private void addRows(List<Integer> numbers) {
        for (int from = 0; from < numbers.size(); from += columns) {
            LinearLayout row = newRow();
            List<Integer> part = new ArrayList<>(numbers.subList(from, Math.min(numbers.size(), from + columns)));
            for (int n : part) row.addView(tiles.get(n), cell());
            for (int i = part.size(); i < columns; i++) row.addView(new View(c), cell());
            rows.add(part);
            if (part.get(0) - watched.size() < sites.size()) siteRows.add(row);
        }
    }

    /** Continue watching's pictures have come (read from the TV's storage): redraw those tiles. */
    void onFrames() {
        if (frames == null || frames.version() == framesShown) return;
        framesShown = frames.version();
        for (int i = 0; i < watched.size() && i < tiles.size(); i++) {
            View old = tiles.get(i);
            boolean chosen = old.hasFocus();               // the viewer is on it: stay on it
            ViewGroup row = (ViewGroup) old.getParent();
            int at = row.indexOfChild(old);
            View fresh = continueTile(watched.get(i));
            row.addView(fresh, at, cell());
            tiles.set(i, fresh);
            if (chosen) fresh.requestFocus();
            row.removeView(old);
        }
        paint(false);
    }

    /** A site's picture has arrived: redraw its tile. */
    void onIcon(String host) {
        for (int i = 0; i < tiles.size() - 1; i++) {
            boolean onWatched = i < watched.size();
            String h = onWatched ? watched.get(i).host() : sites.get(i - watched.size()).host();
            if (!h.equals(host)) continue;
            ViewGroup row = (ViewGroup) tiles.get(i).getParent();
            int at = row.indexOfChild(tiles.get(i));
            row.removeViewAt(at);
            View fresh = onWatched ? continueTile(watched.get(i)) : tile(sites.get(i - watched.size()));
            tiles.set(i, fresh);
            row.addView(fresh, at, cell());
        }
        paint(false);
    }

    private LinearLayout newRow() {
        LinearLayout row = new LinearLayout(c);
        row.setClipChildren(false);
        grid.addView(row);
        return row;
    }

    /** A heading ("Continue watching", "Sports & Live TV"). */
    private TextView section(String name, boolean gapAbove) {
        TextView t = Ui.heading(c, name, 17);
        t.setIncludeFontPadding(false);
        t.setPadding(px(9), px(gapAbove ? 4 : 1), 0, px(6));
        return t;
    }

    private int rowOf(int tile) {
        for (int r = 0; r < rows.size(); r++) if (rows.get(r).contains(tile)) return r;
        return 0;
    }

    /** A tile's place in its row: an even part of it (the card's height follows its width). */
    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(px(9), px(3), px(9), px(7));
        return lp;
    }

    /** Moves the outline. Down into a shorter last row lands on its last tile. */
    void move(int dx, int dy) {
        if (area != TILES) {
            if (dy > 0) area = TILES;
            else if (dx > 0) area = SETTINGS;
            else if (dx < 0) area = SEARCH;
            paint(true);
            return;
        }
        int r = rowOf(selected), column = rows.get(r).indexOf(selected);
        if (dy != 0) {
            int next = r + dy;
            if (next < 0) {
                area = column == perRow(r) - 1 ? SETTINGS : SEARCH;
                paint(true);
                return;
            }
            if (next >= rows.size()) {
                nudge(0, 1);
                return;
            }
            // Straight up or down: rows of four and of five tiles don't line up. Into a shorter row: its last tile.
            List<Integer> to = rows.get(next);
            int under = perRow(next) == perRow(r) ? column : (int) ((column + 0.5f) / perRow(r) * perRow(next));
            selected = to.get(Math.min(under, to.size() - 1));
        } else {
            int next = column + dx;
            if (next < 0 || next >= rows.get(r).size()) {
                nudge(dx, 0);
                return;
            }
            selected = rows.get(r).get(next);
        }
        paint(true);
    }

    private int perRow(int row) {
        return row == 0 && !watched.isEmpty() ? COLUMNS : columns;
    }

    /** Nothing more that way: the tile leans there for a moment, so it's plain the press was seen. */
    private void nudge(int dx, int dy) {
        if (!Ui.moves()) return;
        View card = ((Parts) tiles.get(selected).getTag()).card;
        card.animate().cancel();
        card.setScaleX(CHOSEN);
        card.setScaleY(CHOSEN);
        card.animate().translationX(dx * px(7)).translationY(dy * px(5)).setDuration(60).withEndAction(() ->
                card.animate().translationX(0).translationY(0).setDuration(110));
    }

    /** Puts the outline on a site (by its number among the sites). */
    void select(int index) {
        selectTile(watched.size() + index);
    }

    /** The first website, top left (under Continue watching, if that's there). */
    void selectFirst() {
        selectTile(rows.get(watched.isEmpty() ? 0 : 1).get(0));
    }

    private void selectTile(int tile) {
        area = TILES;
        selected = Math.max(0, Math.min(tiles.size() - 1, tile));
        paint(false);
    }

    /** Draws the outline in the right place and keeps it in view. */
    private void paint(boolean animate) {
        for (int i = 0; i < tiles.size(); i++) outline(tiles.get(i), area == TILES && i == selected, animate);
        glass(search, area == SEARCH);
        glass(settings, area == SETTINGS);
        hints();
        if (chosen != null) chosen.run();
        if (area != TILES) {
            (area == SEARCH ? search : settings).requestFocus();
            scroll.post(() -> scrollTo(0));
            return;
        }
        View tile = tiles.get(selected);
        tile.requestFocus();                           // for TalkBack
        // Keep the whole row in view, without strips of others (once it's laid out).
        scroll.post(() -> {
            View row = (View) tile.getParent();
            if (row == null || row.getParent() != grid) return;      // the tile, or its whole row, was replaced meanwhile
            if (rowOf(selected) == 0) {                // the first row: its heading too
                scrollTo(0);
                return;
            }
            if (whole(row, scrolledTo)) {              // all in view: it stays put
                scrollTo(scrolledTo);
                return;
            }
            // Otherwise the first of these that shows all of it: the top of the list; the section before its own and its
            // own, headings and all (so the screen isn't half empty at the end); just its own; the row above it at the top; the row itself at the top. Always at the start of something, so nothing above
            // is cut. (Scrolling only as far as needed cut the heading above and left a strip of the row below: on the
            // TV, 2026-12-13, a strip of "Add a website".)
            int at = grid.indexOfChild(row), heading = -1, before = -1;
            for (int i = at - 1; i >= 0 && before < 0; i--) {
                if (!(grid.getChildAt(i) instanceof TextView)) continue;
                if (heading < 0) heading = grid.getChildAt(i).getTop();
                else before = grid.getChildAt(i).getTop();
            }
            int[] tries = {0, before, heading, at >= 1 ? startOf(at - 1) : -1, startOf(at)};
            int to = 0;
            for (int t : tries) {
                if (t < 0) continue;
                to = t;
                if (whole(row, t)) break;
            }
            scrollTo(to);
        });
    }

    /** All of a row is in view with the list scrolled to y (its empty margin below may be cut). */
    private boolean whole(View row, int y) {
        return row.getTop() >= y && row.getBottom() - px(4) <= y + scroll.getHeight();
    }

    /** Where the list is scrolled to for something to be at the top: a heading's top; a row's, with the empty margin
     *  of a row above it (room for the chosen card's glow). */
    private int startOf(int child) {
        View v = grid.getChildAt(child);
        boolean afterRow = child > 0 && !(v instanceof TextView) && !(grid.getChildAt(child - 1) instanceof TextView);
        return Math.max(0, v.getTop() - (afterRow ? px(8) : 0));
    }

    /**
     * Scrolls the list to y. Past its end if need be (blank room below), so the top is always the start of something.
     * Whatever the bottom edge would cut fades out: rows show whole, or not at all (the hints say there are more).
     */
    private void scrollTo(int y) {
        scrolledTo = y;
        int visible = scroll.getHeight();
        noStrips(y != scroll.getScrollY() && Ui.moves());
        if (y > grid.getHeight() - visible) {
            grid.setMinimumHeight(y + visible);        // laid out again first: then the scroll
            scroll.post(() -> glideTo(y));
        } else {
            glideTo(y);
        }
    }

    private void noStrips(boolean softly) {
        int bottom = scrolledTo + scroll.getHeight();
        int more = grid.getChildCount() > 0 && grid.getChildAt(grid.getChildCount() - 1).getBottom() - px(8) > bottom ? 1 : 0;
        for (View row : siteRows) if (row.getBottom() - px(8) > bottom) more = 2;
        if (more != below) {
            below = more;
            view.post(this::hints);                    // (not now: the screen may be in the middle of being laid out)
        }
        for (int i = 0; i < grid.getChildCount(); i++) {
            View v = grid.getChildAt(i);
            boolean strip = v.getTop() < bottom && v.getBottom() - px(8) > bottom;     // (px(8): its empty margin)
            float alpha = strip ? 0 : 1;
            if (softly) {
                v.animate().alpha(alpha).setDuration(150);
            } else {
                v.animate().cancel();
                v.setAlpha(alpha);
            }
        }
    }

    private android.animation.ValueAnimator glide;
    private int glideEnd;

    /** The list moves to y from wherever it is, also when it is moving already. (ScrollView's own smooth scroll jumps
     *  when it's asked again within a quarter of a second: with quick presses the rows jerked.) */
    private void glideTo(int y) {
        if (glide != null && glide.isRunning()) {
            if (glideEnd == y) return;
            glide.cancel();
        }
        int from = scroll.getScrollY();
        if (from == y) return;
        if (!Ui.moves() || !view.isShown()) {
            scroll.scrollTo(0, y);
            return;
        }
        glideEnd = y;
        glide = android.animation.ValueAnimator.ofInt(from, y);
        glide.setDuration(Browser.GLIDE_MS);
        glide.setInterpolator(Browser.GLIDE);
        glide.addUpdateListener(a -> scroll.scrollTo(0, (int) a.getAnimatedValue()));
        glide.start();
    }

    /** The search box and the settings button: a panel edged with a line; chosen, the yellow edge and a warm glow. */
    private void glass(View v, boolean on) {
        int k = (v == search ? 0 : 2) + (on ? 1 : 0);
        if (glassPlates[k] == null) {
            Ui.Plate p = new Ui.Plate(c.getColor(on ? R.color.field : R.color.panel), c.getColor(on ? R.color.focus : R.color.line),
                    px(on ? 3 : 1), px(8), 0, 0);
            glassPlates[k] = on ? p.glow(glow(0.45f), px(10)) : p;
        }
        if (v.getBackground() != glassPlates[k]) v.setBackground(glassPlates[k]);
    }

    private final Ui.Plate[] glassPlates = new Ui.Plate[4];    // the search box's and settings' two looks, made once

    /** The yellow of whatever is chosen, see-through by `alpha` (its glow). */
    private int glow(float alpha) {
        return (c.getColor(R.color.focus) & 0x00FFFFFF) | ((int) (alpha * 255) << 24);
    }

    /** Not chosen: the card with a thin edge and a soft shadow. Chosen: a little bigger, with the yellow edge and a
     *  warm glow all round (starlight, as the Apple TV 1.9.4), and its name in yellow. */
    private void outline(View tile, boolean on, boolean animate) {
        Parts p = (Parts) tile.getTag();
        if (p.on == null) {
            p.on = new Ui.Plate(p.top, p.bottom, c.getColor(R.color.focus), px(2.5f), px(CORNER), 0, 0).glow(glow(0.5f), px(13));
            p.off = new Ui.Plate(p.top, p.bottom, c.getColor(R.color.line), px(1), px(CORNER), 0, 0);
        }
        Ui.Plate want = on ? p.on : p.off;
        if (p.card.getBackground() != want) p.card.setBackground(want);
        if (p.framed) {
            if (p.edgeOn == null) {
                p.edgeOn = new Ui.Plate(0, 0, c.getColor(R.color.focus), px(2.5f), px(CORNER), 0, 0);
                p.edgeOff = new Ui.Plate(0, 0, 0x33FFFFFF, px(1), px(CORNER), 0, 0);
            }
            p.card.setForeground(on ? p.edgeOn : p.edgeOff);
        }
        // A name too long for its card glides along while it is chosen (Android TV's way); otherwise it ends in "...".
        p.title.setEllipsize(on && !p.wraps ? android.text.TextUtils.TruncateAt.MARQUEE : android.text.TextUtils.TruncateAt.END);
        p.title.setMarqueeRepeatLimit(-1);
        p.title.setSelected(on);
        p.card.setElevation(on ? 0 : px(5));
        tile.setZ(on ? px(10) : 0);
        p.title.setTextColor(c.getColor(on ? R.color.focus : R.color.text));
        float size = on ? CHOSEN : 1f, down = on ? px(5) : 0;
        if (animate) {
            p.card.animate().scaleX(size).scaleY(size).translationX(0).translationY(0).setDuration(150).setInterpolator(new DecelerateInterpolator());
            p.title.animate().translationY(down).setDuration(150);
            p.detail.animate().translationY(down).setDuration(150);
        } else {
            p.card.animate().cancel();
            p.card.setTranslationX(0);
            p.card.setTranslationY(0);
            p.card.setScaleX(size);
            p.card.setScaleY(size);
            p.title.setTranslationY(down);
            p.detail.setTranslationY(down);
        }
    }

    // ------------------------------------------------------------ tiles

    /** What a tile is made of, kept on it (its tag). */
    private static final class Parts {
        Card card;
        TextView title, detail;
        int top, bottom;                               // the card's colours, top to bottom
        Ui.Plate on, off;                              // the card's two looks, made once
        boolean wraps;                                 // the name takes two lines
        boolean framed;                                // a picture fills the card: its edge is drawn over it
        Ui.Plate edgeOn, edgeOff;
    }

    /** A card as wide as its place, CARD of that high; the picture in the middle at `art` of the card's height. */
    private static final class Card extends FrameLayout {
        float art = 0.6f;
        View picture;

        Card(Context c) {
            super(c);
            setClipChildren(false);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.px(v.getContext(), CORNER));
                }
            });
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec), h = Math.round(w * CARD);
            if (picture != null && picture.getLayoutParams() != null) {
                int side = Math.round(h * art);
                picture.getLayoutParams().width = side;
                picture.getLayoutParams().height = side;
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    private View tile(Site site) {
        int color = COLORS[Math.floorMod(site.domain().hashCode(), COLORS.length)];
        return iconTile(site.name, site.name, site.domain(), icons.get(site.host()), color, -1);
    }

    /** A Continue watching tile: the site's card, the page's title, the site and time left, how much is watched. */
    private View continueTile(Watched.Entry e) {
        String host = e.host();
        int color = COLORS[Math.floorMod(Hosts.site(host).hashCode(), COLORS.length)];
        String left = e.left(), detail = Hosts.plain(host) + (left.isEmpty() ? "" : "  ·  " + left);
        Bitmap frame = frames == null ? null : frames.get(e.url);
        View tile = frame != null ? frameTile(e, frame, icons.get(host), color, detail)
                : iconTile("Continue " + e.title, e.title, detail, icons.get(host), color, e.part());
        if (left.isEmpty()) {                          // a game: both teams' names in full, instead of the site's address (its card says that)
            Parts p = (Parts) tile.getTag();
            p.wraps = true;
            p.title.setSingleLine(false);
            p.title.setMaxLines(2);
            p.title.setTextSize(15);
            p.title.setPadding(px(4), px(6), px(4), 0);           // (no taller than a name with a line under it)
            p.detail.setVisibility(View.GONE);
        }
        return tile;
    }

    /**
     * A Continue watching tile with a moment of the show (YouTube's and Netflix's way): the picture fills the card,
     * the website's little icon in its corner, a shade along the bottom under the line of how much is watched.
     */
    private View frameTile(Watched.Entry e, Bitmap frame, Bitmap icon, int color, String detail) {
        LinearLayout tile = tileBox("Continue " + e.title);
        Parts p = (Parts) tile.getTag();
        p.top = p.bottom = 0xFF05070D;                 // under the picture (the glow is the card's)
        p.framed = true;
        float r = px(CORNER);
        ImageView shot = new ImageView(c);
        shot.setImageBitmap(frame);
        shot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        shot.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        shot.setClipToOutline(true);
        p.card.addView(shot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000});
        shade.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        View under = new View(c);
        under.setBackground(shade);
        p.card.addView(under, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46), Gravity.BOTTOM));
        View badge = picture(c, icon, Hosts.plain(e.host()), color, 30);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(px(30), px(30), Gravity.TOP | Gravity.START);
        bp.setMargins(px(9), px(9), 0, 0);
        badge.setElevation(px(2));
        p.card.addView(badge, bp);
        watchedLine(p, e.part());
        labels(tile, p, e.title, detail);
        return tile;
    }

    private View addTile() {
        LinearLayout tile = tileBox("Add a website");
        Parts p = (Parts) tile.getTag();
        // A faint lift of the sky, the + in the middle. (Solid, not see-through: the chosen glow lies behind the card.)
        p.top = Icons.skyMix(0xFFFFFFFF, 0.14f);
        p.bottom = Icons.skyMix(0xFFFFFFFF, 0.08f);
        ImageView plus = Ui.icon(c, R.drawable.ic_add, c.getColor(R.color.text));
        p.card.art = 0.42f;
        put(p, plus);
        labels(tile, p, "Add a website", " ");
        return tile;
    }

    /**
     * A site as a card that is its icon (the Apple TV's IconTile): on the colour of the icon's own background when its
     * edges are one colour (the picture then fills the card), else a light card behind a dark logo, or a deep tint of
     * its colour behind a light one. No icon yet: its first letter, big, on its colour. Its name and address under it.
     */
    private View iconTile(String description, String name, String detail, Bitmap icon, int color, float watched) {
        LinearLayout tile = tileBox(description);
        Parts p = (Parts) tile.getTag();
        if (icon != null) {
            Icons.Look look = Icons.look(icon);
            boolean big = icon.getWidth() >= 96;
            if (look.edge != 0) {
                p.top = p.bottom = look.edge;
                p.card.art = big ? 0.9f : 0.56f;
            } else if (look.dark) {
                p.top = 0xFFF4EFE9;
                p.bottom = 0xFFE4DCD3;
                p.card.art = big ? 0.66f : 0.5f;
            } else {
                int tint = Icons.mainColor(icon, color);
                p.top = Icons.skyMix(tint, 0.55f);
                p.bottom = Icons.skyMix(tint, 0.3f);
                p.card.art = big ? 0.7f : 0.5f;
            }
            ImageView v = new ImageView(c);
            v.setImageBitmap(icon);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (look.edge == 0 && !hasClearEdges(icon)) {          // a picture with a background of its own: rounded, not a hard square
                v.setBackground(Ui.round(c, 0xFF000000, CORNER));
                v.setClipToOutline(true);
            }
            put(p, v);
        } else {
            p.top = color;
            p.bottom = Icons.skyMix(color, 0.62f);
            TextView letter = Ui.text(c, firstLetter(name), 52, R.color.text, Ui.BOLD);
            letter.setIncludeFontPadding(false);
            p.card.addView(letter, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
        watchedLine(p, watched);
        labels(tile, p, name, detail);
        return tile;
    }

    /** A thin line along the card's bottom: how much is watched (0..1; below 0: not known, no line). */
    private void watchedLine(Parts p, float watched) {
        if (watched < 0) return;
        LinearLayout track = Ui.row(c);
        track.setBackgroundColor(0x59000000);
        View done = new View(c);
        done.setBackgroundColor(c.getColor(R.color.focus));
        track.addView(done, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(0.02f, watched)));
        track.addView(new View(c), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(0.001f, 1 - watched)));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(4), Gravity.BOTTOM);
        tp.setMargins(px(14), 0, px(14), px(9));
        p.card.addView(track, tp);
    }

    private void put(Parts p, View picture) {
        p.card.picture = picture;
        p.card.addView(picture, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
    }

    private void labels(LinearLayout tile, Parts p, String name, String detail) {
        p.title = Ui.oneLine(Ui.text(c, name, 16, R.color.text, Ui.SEMIBOLD));
        p.title.setGravity(Gravity.CENTER);
        p.title.setIncludeFontPadding(false);
        p.title.setPadding(px(4), px(7), px(4), px(2));
        tile.addView(p.title, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        p.detail = Ui.oneLine(Ui.text(c, detail, 13, R.color.text_dim, Ui.REGULAR));
        p.detail.setGravity(Gravity.CENTER);
        p.detail.setIncludeFontPadding(false);
        p.detail.setPadding(px(4), 0, px(4), 0);
        tile.addView(p.detail, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout tileBox(String description) {
        LinearLayout tile = Ui.column(c);
        tile.setClipChildren(false);
        Parts p = new Parts();
        p.card = new Card(c);
        tile.addView(p.card, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tile.setTag(p);
        clickable(tile, description, () -> {
            int at = tiles.indexOf(tile);
            if (at < 0) return;
            selectTile(at);
            listener.onClicked();
        });
        return tile;
    }

    /** A site's picture on a rounded plate, or a colored circle with its first letter (menus, the bar, "Opening…"). */
    static View picture(Context c, Bitmap icon, String name, int color, int sizeDp) {
        if (icon == null) {
            TextView letter = Ui.text(c, firstLetter(name), sizeDp * 0.47f, R.color.text, Ui.BOLD);
            letter.setGravity(Gravity.CENTER);
            letter.setIncludeFontPadding(false);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{color, Icons.skyMix(color, 0.72f)});
            g.setShape(GradientDrawable.OVAL);
            letter.setBackground(g);
            return letter;
        }
        ImageView v = new ImageView(c);
        v.setImageBitmap(icon);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        boolean small = icon.getWidth() < 64;          // keep little icons crisp: smaller, on a plate
        int pad = Ui.px(c, sizeDp * (small ? 0.22f : hasClearEdges(icon) ? 0.14f : 0f));
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(Ui.round(c, pad > 0 ? 0xFFF7F1EA : 0xFFFFFFFF, sizeDp * 0.26f));
        v.setClipToOutline(true);
        return v;
    }

    private static boolean hasClearEdges(Bitmap b) {
        int w = b.getWidth() - 1, h = b.getHeight() - 1;
        return Color.alpha(b.getPixel(w / 2, 0)) < 200 || Color.alpha(b.getPixel(0, h / 2)) < 200
                || Color.alpha(b.getPixel(w, h / 2)) < 200 || Color.alpha(b.getPixel(w / 2, h)) < 200;
    }

    private static String firstLetter(String name) {
        // Code points, so an emoji or accented first letter isn't cut in half.
        return name.isEmpty() ? "?"
                : new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.getDefault());
    }

    // ------------------------------------------------------------ hints

    private void hints() {
        boolean onWatched = area == TILES && selected < watched.size();
        boolean onSite = area == TILES && !onWatched && selected() < sites.size();
        boolean usual = onSite && sites.get(selected()).id != null;
        String ok = area == SEARCH ? "Type" : area == SETTINGS ? "Settings" : onWatched ? "Continue" : onSite ? "Open" : "Add";
        String hold = onSite || onWatched ? (onWatched ? "Remove" : usual ? "Change or hide" : "Change or remove") : null;
        // More rows of websites further down (rows show whole, so nothing of them peeks out).
        String more = area != TILES || below == 0 ? null : below == 2 ? "More websites" : "Add a website";
        String now = ok + "/" + hold + more;
        if (now.equals(shownHints)) return;                    // the same as already shown (most arrow presses)
        shownHints = now;
        hints.removeAllViews();
        Ui.hint(hints, "OK", ok, 15, 26);
        if (hold != null) Ui.hint(hints, "Hold OK", hold, 15, 26);
        if (more != null) Ui.hint(hints, "\u25bc", more, 15, 26);
        Ui.hint(hints, "Back", "Exit", 15, 26);
    }

    private String shownHints = "";

    private int px(float dp) {
        return Ui.px(c, dp);
    }
}

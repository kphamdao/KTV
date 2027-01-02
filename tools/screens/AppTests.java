package com.familybrowser.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The real KTV app on this computer (Robolectric), no TV: it starts, My Websites, the usual sites, hiding and showing,
 * Settings, the update offer, the menu bar, carrying on into the next episode, a frozen video. Pages don't load here
 * (no web engine), so what pages do is checked in Firefox instead (tools/firefox). Run by tools/screens/run.sh.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppTests {

    // ------------------------------------------------------------ no GitHub here

    // The app reads the usual sites' list and the update file from GitHub. In the checks those reads fail at once, as
    // with no internet: otherwise what the live list says that day (a site that moved) pops up a question mid-check,
    // sometimes, depending on how fast GitHub answers. Checks that need a list hand it to the app themselves.
    private static final java.net.ProxySelector REAL_PROXIES = java.net.ProxySelector.getDefault();

    @org.junit.Before
    public void noGitHub() {
        java.net.ProxySelector.setDefault(new java.net.ProxySelector() {
            @Override
            public List<java.net.Proxy> select(java.net.URI uri) {
                if ("raw.githubusercontent.com".equals(uri.getHost())) {     // nothing listens there: refused
                    return java.util.Collections.singletonList(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                            new java.net.InetSocketAddress("127.0.0.1", 9)));
                }
                return REAL_PROXIES != null ? REAL_PROXIES.select(uri) : java.util.Collections.singletonList(java.net.Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(java.net.URI uri, java.net.SocketAddress address, java.io.IOException e) {}
        });
    }

    @org.junit.After
    public void gitHubBack() {
        java.net.ProxySelector.setDefault(REAL_PROXIES);
    }

    // ------------------------------------------------------------ helpers

    private static MainActivity start() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle();
        return a;
    }

    private static void idle() {
        ShadowLooper.idleMainLooper();
    }

    private static SharedPreferences prefs() {
        return RuntimeEnvironment.getApplication().getSharedPreferences("family_browser", Context.MODE_PRIVATE);
    }

    private static void press(MainActivity a, int code) {
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        idle();
    }

    @SuppressWarnings("unchecked")
    private static <T> T get(Object o, String name) throws Exception {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return (T) f.get(o);
            } catch (NoSuchFieldException e) {
                // look further up
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void set(Object o, String name, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        for (Method m : o.getClass().getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                m.setAccessible(true);
                Object r = m.invoke(o, args);
                idle();
                return r;
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static SiteStore store(MainActivity a) throws Exception {
        return get(a, "store");
    }

    private static Overlays overlays(MainActivity a) throws Exception {
        return get(a, "overlays");
    }

    /** The words on the overlay on top (a sheet, the bar), or "" with none. */
    private static String top(MainActivity a) throws Exception {
        Overlays o = overlays(a);
        if (!o.any()) return "";
        StringBuilder b = new StringBuilder();
        words(o.top().root, b);
        return b.toString();
    }

    private static void words(View v, StringBuilder b) {
        if (v instanceof TextView) b.append(((TextView) v).getText()).append(" | ");
        if (v.getContentDescription() != null) b.append('[').append(v.getContentDescription()).append("] ");
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) words(((ViewGroup) v).getChildAt(i), b);
    }

    /** Clicks the row (or button) of the top overlay that shows these words. */
    private static void choose(MainActivity a, String label) throws Exception {
        View row = find(overlays(a).top().root, label);
        assertNotNull("no \"" + label + "\" in: " + top(a), row);
        row.performClick();
        idle();
    }

    private static View find(View v, String label) {
        if (v.isClickable() && v.hasOnClickListeners()) {
            if (label.equals(String.valueOf(v.getContentDescription()))) return v;
            if (v instanceof ViewGroup) {
                StringBuilder b = new StringBuilder();
                words(v, b);
                if (b.toString().contains(label + " | ")) return v;
            }
            if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
        }
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View f = find(((ViewGroup) v).getChildAt(i), label);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static List<String> tileNames(MainActivity a) throws Exception {
        List<String> out = new ArrayList<>();
        for (Site s : store(a).sites) out.add(s.name);
        return out;
    }

    // ------------------------------------------------------------ My Websites and the usual sites

    @Test
    public void aFreshTvGetsTheUsualSites() throws Exception {
        MainActivity a = start();
        List<String> names = tileNames(a);
        assertTrue(names.toString(), names.containsAll(java.util.Arrays.asList("CrackStreams", "FlixTor", "kisskh", "PPV", "BuffStreams", "Miruro")));
        assertFalse(overlays(a).any());
    }

    @Test
    public void anOldTileAtAnOldAddressBecomesTheUsualSiteAndIsAskedToMove() throws Exception {
        prefs().edit().putString("sites", "[{\"name\":\"crackstream.mx\",\"url\":\"https://crackstreams.mx/\"},"
                + "{\"name\":\"flexor.To\",\"url\":\"https://flixtor.to/\"}]").commit();
        MainActivity a = start();
        Site cs = store(a).find("crackstreams");
        assertNotNull(tileNames(a).toString(), cs);
        assertEquals("CrackStreams", cs.name);                 // an address for a name: the list's name
        assertEquals("FlixTor", store(a).find("flixtor").name);
        assertEquals(6, store(a).sites.size());                // the usual sites: no second CrackStreams
        prefs().edit().remove("movesAsked").commit();
        call(a, "askAboutMoves");
        String sheet = top(a);
        assertTrue(sheet, sheet.contains("A website has a new address") && sheet.contains("crackstreams.fi"));
        choose(a, "Update");
        assertEquals("crackstreams.fi", store(a).find("crackstreams").host());
        assertFalse(overlays(a).any());
        call(a, "askAboutMoves");                               // asked once: not again
        assertFalse(overlays(a).any());
    }

    @Test
    public void aUsualSiteIsHiddenAndShownAgain() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        int at = tileNames(a).indexOf("kisskh");
        home.select(at);
        press(a, KeyEvent.KEYCODE_MENU);                        // the tile's menu (what Hold OK opens)
        assertTrue(top(a), top(a).contains("Hide"));
        choose(a, "Hide");
        assertTrue(top(a), top(a).contains("Hide kisskh?"));
        choose(a, "Hide");
        assertFalse(tileNames(a).contains("kisskh"));
        assertTrue(store(a).hidden().contains("kisskh"));
        call(a, "showSettings");
        assertTrue(top(a), top(a).contains("Hidden websites") && top(a).contains("Check for updates") && top(a).contains("KTV "));
        choose(a, "Hidden websites");
        choose(a, "Show kisskh");
        assertTrue(tileNames(a).contains("kisskh"));
        assertFalse(store(a).hidden().contains("kisskh"));
    }

    /** A site taken off the list on GitHub leaves My Websites too; a website the viewer added stays, whatever it is. */
    @Test
    public void aSiteTakenOffTheListLeavesMyWebsites() throws Exception {
        MainActivity a = start();
        List<Site> tiles = store(a).sites;
        tiles.add(2, new Site("Old Site", "https://oldsite.example/", "oldsite", "https://oldsite.example/"));   // on the list once
        tiles.add(3, new Site("Another", "https://another.example/", "another", null));         // typed in, then on the list
        tiles.add(new Site("BBC News", "https://www.bbc.com/news"));
        HomeScreen home = get(a, "home");
        home.show(tiles, tiles.size() - 1);
        call(a, "settleTiles");
        assertEquals(java.util.Arrays.asList("CrackStreams", "PPV", "BuffStreams", "FlixTor", "kisskh", "Miruro", "BBC News"), tileNames(a));
        assertTrue(home.selected() < tiles.size());
        call(a, "settleTiles");
        assertEquals(7, tileNames(a).size());
        SiteList none = new SiteList(null, null);                       // no list to go by: nothing goes
        assertFalse(none.settle(tiles, java.util.Collections.emptyList()));
        assertEquals(7, tiles.size());
    }

    @Test
    public void arrowsOnMyWebsitesDontReachPastAnOpenMenu() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        home.select(0);
        call(a, "showSettings");
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(0, home.selected());                       // the start screen behind didn't move
        press(a, KeyEvent.KEYCODE_BACK);
        assertFalse(overlays(a).any());
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(1, home.selected());
    }

    // ------------------------------------------------------------ opening a tile

    private static Site tile(MainActivity a, String id) throws Exception {
        Site s = store(a).find(id);
        assertNotNull(id, s);
        return s;
    }

    @Test
    public void aTileWhoseSiteForwardsToItsNewAddressMovesThere() throws Exception {
        prefs().edit().putString("sites", "[{\"name\":\"CrackStreams\",\"url\":\"https://crackstreams.mx/\"}]").commit();
        MainActivity a = start();
        Site cs = tile(a, "crackstreams");
        call(a, "openSite", cs);
        choose(a, "Open the old address");          // (the list says .sc: asked first; this checks the old one forwarding)
        assertTrue((Boolean) get(a, "browsing"));
        call(a, "checkTileMoved", "https://www.ad-network.example/landing");    // an ad page on the way: not a move
        assertEquals("crackstreams.mx", cs.host());
        call(a, "checkTileMoved", "https://crackstreams.sc/");
        assertEquals("crackstreams.sc", cs.host());
        assertEquals("crackstreams.sc", tile(a, "crackstreams").host());         // kept
    }

    @Test
    public void aUsualSiteThatDoesntOpenTriesItsOtherAddressAndMovesThere() throws Exception {
        MainActivity a = start();
        Site k = tile(a, "kisskh");
        call(a, "openSite", k);
        assertTrue((Boolean) call(a, "tryOtherAddress", "https://kisskh.co/"));   // kisskh.co doesn't open
        call(a, "checkTileMoved", "https://kisskh.la/");                           // kisskh.la did
        assertEquals("kisskh.la", k.host());
        assertFalse((Boolean) call(a, "tryOtherAddress", "https://kisskh.la/"));  // none left to try
    }

    @Test
    public void theMenuHasAFewNamedButtonsAndRemovingASiteIsAskedFirst() throws Exception {
        MainActivity a = start();
        call(a, "openSite", tile(a, "flixtor"));
        Browser b = get(a, "browser");
        String host = b.host();
        call(a, "showBar");
        String bar = top(a);
        for (String name : new String[]{"My Websites", "Back", "Search", "Reload", "Full screen", "More"}) {
            assertTrue(name + " in " + bar, bar.contains(name + " | "));        // its name shows, chosen or not
        }
        assertTrue(host + ": " + bar, bar.contains("[Search this website]"));
        assertFalse("nothing on the bar takes a site away: " + bar, bar.contains("Remove"));
        choose(a, "More");
        assertTrue(top(a), top(a).contains("Page size") && top(a).contains("Saved sign-ins"));
        choose(a, "Remove from My Websites");
        assertTrue("asked first", tileNames(a).contains("FlixTor"));
        choose(a, "Remove");
        assertFalse(tileNames(a).contains("FlixTor"));
        assertTrue(store(a).hidden().contains("flixtor"));                      // a usual site: hidden, not gone
    }

    // A long press on a link made the engine drag it, and no button did anything any more (seen in the emulator,
    // 2026-12-22): OK pressed slowly is a click by itself, well before it would count as a long press.
    @Test
    public void okPressedSlowlyIsAClickNotALongPress() throws Exception {
        MainActivity a = start();
        call(a, "openSite", tile(a, "flixtor"));
        Field painted = MainActivity.class.getDeclaredField("paintedAt");
        painted.setAccessible(true);
        painted.setLong(a, android.os.SystemClock.uptimeMillis());
        call(a, "uncoverNow");
        idle();
        Pointer p = get(a, "pointer");
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        assertNotNull("the finger is down", get(p, "touchView"));
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertNull("up again, OK still held", get(p, "touchView"));
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertNull("and not down once more", get(p, "touchView"));
    }

    @Test
    public void leftGoesBackOutOfASidePanel() throws Exception {
        MainActivity a = start();
        call(a, "showSettings");
        assertTrue(overlays(a).any());
        overlays(a).top().onArrow(Pointer.LEFT);
        idle();
        assertFalse(overlays(a).any());
    }

    /** My Websites in sections, by the list's word; the viewer's own at the end, with "Add a website". */
    @Test
    public void sitesStandUnderTheirSections() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        store(a).sites.add(new Site("BBC News", "https://www.bbc.com/news"));
        home.show(store(a).sites, 0);
        List<String> names = tileNames(a);
        assertEquals("CrackStreams", names.get(home.selected()));
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("PPV", names.get(home.selected()));
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("under it, the second of the shows", "kisskh", names.get(home.selected()));
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("Add a website, after the viewer's own", store(a).sites.size(), home.selected());
        press(a, KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals("BBC News", names.get(home.selected()));

        // The tile's menu moves it to another section, and that is kept.
        press(a, KeyEvent.KEYCODE_MENU);
        choose(a, "Move to another section");
        assertTrue(top(a), top(a).contains("Move BBC News") && top(a).contains("Movies & TV shows") && !top(a).contains("Added by you"));
        choose(a, "Sports & Live TV");
        Site bbc = store(a).sites.get(names.indexOf("BBC News"));
        assertEquals("Sports & Live TV", store(a).section(bbc));
        assertEquals("the outline goes with it", "BBC News", names.get(home.selected()));
        press(a, KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals("BuffStreams", names.get(home.selected()));
        SiteStore again = new SiteStore(a);
        assertEquals("Sports & Live TV", again.section(again.sites.get(again.sites.size() - 1)));

        // Earlier and later: among those of its own section.
        Site flix = store(a).find("flixtor"), kiss = store(a).find("kisskh"), crack = store(a).find("crackstreams");
        home.select(store(a).sites.indexOf(flix));
        press(a, KeyEvent.KEYCODE_MENU);
        choose(a, "Move earlier");
        assertTrue("first of its section already", store(a).sites.indexOf(flix) > store(a).sites.indexOf(crack));
        home.select(store(a).sites.indexOf(flix));
        press(a, KeyEvent.KEYCODE_MENU);
        choose(a, "Move later");
        assertTrue(store(a).sites.indexOf(flix) > store(a).sites.indexOf(kiss));

        // A usual site put back where the list has it follows the list again.
        home.select(store(a).sites.indexOf(kiss));
        press(a, KeyEvent.KEYCODE_MENU);
        choose(a, "Move to another section");
        choose(a, "Added by you");
        assertEquals("", store(a).section(kiss));
        home.select(store(a).sites.indexOf(kiss));
        press(a, KeyEvent.KEYCODE_MENU);
        choose(a, "Move to another section");
        choose(a, "Movies & TV shows");
        assertNull(kiss.section);
    }

    /** The rows are made anew just as the outline was moving to a lower one (it crashed: that row was gone). */
    @Test
    public void rowsMadeAnewWhileTheOutlineMoves() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).pause();
        for (int i = store(a).sites.size(); i >= 0; i--) {
            home.select(i);
            home.show(store(a).sites, i);
            home.show(store(a).sites, 0);
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(0, home.selected());
    }

    @Test
    public void fourOrFiveSitesAreInOneRow() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        home.setSections(null);                                 // (a list without sections: all in one)
        List<Site> sites = new ArrayList<>();
        for (int i = 1; i <= 4; i++) sites.add(new Site("Site " + i, "https://site" + i + ".example/"));
        home.show(sites, 0);
        home.select(3);
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("nothing further: it stays", 3, home.selected());
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(4, home.selected());                       // "Add a website", on its own below
        sites.add(new Site("BBC News", "https://www.bbc.com/news"));
        home.show(sites, 0);
        for (int i = 0; i < 4; i++) press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("the fifth, straight along", 4, home.selected());
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("nothing further: it stays", 4, home.selected());
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(5, home.selected());                       // "Add a website", on its own below
        // Four tiles above five: Down and Up go to what lies under (or over) it.
        Watched w = get(a, "watched");
        for (int i = 1; i <= 4; i++) w.note("https://show" + i + ".example/x", "Show " + i);
        home.setWatched(w.all());
        home.select(4);
        press(a, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals("over the fifth: the fourth of four", "Show 1", home.selectedWatched().title);
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("under the fourth of four: the fifth", 4, home.selected());
    }

    @Test
    public void aGameLeavesContinueWatchingWhenItsOver() throws Exception {
        MainActivity a = start();
        Watched w = get(a, "watched");
        w.note("https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", "X Episode 2");
        w.note("https://crackstreams.fi/stream/a-vs-b", "A vs B");
        call(a, "showWatched");
        assertEquals("both, just watched", 2, w.all().size());
        android.content.SharedPreferences p = get(w, "prefs");
        p.edit().putString("list", p.getString("list", "").replaceAll("\"w\":\\d+", "\"w\":1000")).commit();     // long ago
        call(a, "showWatched");
        assertEquals("the show stays, the game goes", 1, w.all().size());
        assertEquals("X Episode 2", w.all().get(0).title);
    }

    @Test
    public void searchEngineBaitIsNotInAGamesName() {
        assertEquals("Bucks vs Spurs", Hosts.title("Bucks vs Spurs | CrackStreams | NCAAB Streams Reddit", "crackstreams.fi"));
        assertEquals("Western Michigan vs Texas State", Hosts.title("Western Michigan vs Texas State | NFL99 | NCCAFStreams Reddit", "nfl99.com"));
    }

    @Test
    public void theSitesCrackStreamsSendsItsViewersToGetItsTouches() {
        assertEquals("crackstreams", SiteFit.linked("nfl99.com"));
        assertEquals("crackstreams", SiteFit.linked("www.methstreams.fi"));
        assertNull(SiteFit.linked("example.com"));
    }

    @Test
    public void downIntoAShorterRowLandsOnItsLastTile() throws Exception {
        MainActivity a = start();                               // three sports sites, three with shows, "Add a website"
        HomeScreen home = get(a, "home");
        home.select(5);
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(store(a).sites.size(), home.selected());   // "Add a website", the only tile below
        press(a, KeyEvent.KEYCODE_DPAD_UP);
        press(a, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(0, home.selected());
        press(a, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(HomeScreen.SEARCH, home.area());           // up from the first row: the search box
    }

    @Test
    public void aContinueWatchingTileCanBeRemoved() throws Exception {
        MainActivity a = start();
        Watched w = get(a, "watched");
        w.note("https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", "X Episode 2");
        w.progress("https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", 600, 2700);
        HomeScreen home = get(a, "home");
        home.setWatched(w.all());
        idle();
        assertNotNull(home.selectedWatched());                  // just watched: the outline is on it
        press(a, KeyEvent.KEYCODE_MENU);
        assertFalse("nothing is asked", overlays(a).any());
        assertTrue(w.all().isEmpty());
        assertNull(home.selectedWatched());
    }

    // A usual site that loads but shows nothing: once more by itself, then the viewer is told.
    @Test
    public void aPageThatStaysEmptyIsLoadedAgainOnceThenSaidSo() throws Exception {
        MainActivity a = start();
        call(a, "openSite", store(a).sites.get(0));
        Loading loading = get(a, "loading");
        set(a, "paintedAt", android.os.SystemClock.uptimeMillis() - 9500);
        set(a, "saidEmptyAt", android.os.SystemClock.uptimeMillis());
        assertTrue("covered at first", loading.covering());
        assertTrue("one of the usual sites", (boolean) (Boolean) call(get(a, "browser"), "knownSite"));
        call(a, "uncover");
        assertTrue("not shown empty", loading.covering());
        assertTrue("loaded again", (boolean) (Boolean) get(a, "emptyBefore"));
        assertFalse("not yet", overlays(a).any());
        assertTrue((boolean) (Boolean) call(a, "stayedEmpty"));
        assertTrue(top(a), top(a).contains("isn't loading") && top(a).contains("Try again") && top(a).contains("My Websites"));
        choose(a, "My Websites");
        assertFalse((boolean) (Boolean) get(a, "browsing"));
    }

    // A page that paints nothing at all (not even an empty page) was a black screen with the yellow line, for good.
    @Test
    public void aPageThatNeverPaintsIsLoadedAgainOnceThenSaidSo() throws Exception {
        MainActivity a = start();
        call(a, "openSite", store(a).sites.get(0));
        Loading loading = get(a, "loading");
        ShadowLooper.idleMainLooper(14500, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue("loaded again", (boolean) (Boolean) get(a, "emptyBefore"));
        assertTrue("still covered: not a black screen", loading.covering());
        assertFalse("not yet", overlays(a).any());
        ShadowLooper.idleMainLooper(14500, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(overlays(a).any());
        assertTrue(top(a), top(a).contains("isn't loading") && top(a).contains("Restart KTV"));
    }

    // Back on My Websites closes KTV's screen, not its process: the next one started with every website's clock still stopped
    // (kisskh and Miruro stayed black, half loaded).
    @Test
    public void aScreenMadeAnewStartsThePagesClockAgain() throws Exception {
        org.robolectric.android.controller.ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        ((Browser) get(c.get(), "browser")).prepare();
        c.pause().stop();
        assertTrue("stopped behind other apps", (boolean) (Boolean) get(get(c.get(), "browser"), "timersPaused"));
        c.destroy();
        MainActivity next = start();
        ((Browser) get(next, "browser")).prepare();
        assertFalse("running again", (boolean) (Boolean) get(get(next, "browser"), "timersPaused"));
        // Opened again at once: the old screen stops only after the new one is up.
        org.robolectric.android.controller.ActivityController<MainActivity> old = Robolectric.buildActivity(MainActivity.class).setup();
        ((Browser) get(old.get(), "browser")).prepare();
        MainActivity quick = start();
        ((Browser) get(quick, "browser")).prepare();
        old.pause().stop().destroy();
        assertFalse("the new screen's pages go on", (boolean) (Boolean) get(get(quick, "browser"), "timersPaused"));
    }

    // Settings > Restart or reset KTV: a restart loses nothing; a reset takes everything, the saved sign-ins only when asked.
    @Test
    public void restartKeepsEverythingAndResetStartsAsNew() throws Exception {
        int[] ended = new int[1];
        Runnable before = Reset.end;
        Reset.end = () -> ended[0]++;
        try {
            MainActivity a = start();
            store(a).set("speed", 2);
            a.getSharedPreferences("vault", 0).edit().putString("data", "kept").commit();
            a.getSharedPreferences("watched", 0).edit().putString("x", "y").commit();
            java.io.File cookies = new java.io.File(a.getDataDir(), "app_webview/Default/Cookies");
            assertTrue(cookies.getParentFile().isDirectory() || cookies.getParentFile().mkdirs());
            java.nio.file.Files.write(cookies.toPath(), new byte[]{1});
            call(a, "showSettings");
            choose(a, "Restart or reset KTV");
            assertTrue(top(a), top(a).contains("nothing is lost"));
            choose(a, "Restart KTV");
            assertEquals(1, ended[0]);
            assertEquals(MainActivity.class.getName(), org.robolectric.Shadows.shadowOf(a).getNextStartedActivity().getComponent().getClassName());
            Reset.atStart(a);
            assertEquals(2, a.getSharedPreferences("family_browser", 0).getInt("speed", 1));
            assertTrue(cookies.exists());

            call(a, "askReset");
            assertTrue(top(a), top(a).contains("can't be undone"));
            choose(a, "Cancel");
            assertEquals("Cancel does nothing", 1, ended[0]);
            call(a, "askReset");
            choose(a, "Reset, keep saved sign-ins");
            assertEquals(2, ended[0]);
            assertTrue("not before it starts again", cookies.exists());
            Reset.atStart(a);
            assertEquals(1, a.getSharedPreferences("family_browser", 0).getInt("speed", 1));
            assertFalse(a.getSharedPreferences("watched", 0).contains("x"));
            assertFalse("signed out of websites", cookies.exists());
            assertEquals("kept", a.getSharedPreferences("vault", 0).getString("data", null));

            a.getSharedPreferences("family_browser", 0).edit().putInt("speed", 2).commit();
            Reset.atStart(a);
            assertEquals("only once", 2, a.getSharedPreferences("family_browser", 0).getInt("speed", 1));
            call(a, "askReset");
            choose(a, "Erase everything");
            Reset.atStart(a);
            assertFalse(a.getSharedPreferences("vault", 0).contains("data"));
        } finally {
            Reset.end = before;
        }
    }

    // A click counts for the page it was made on: the next page's video is started even if the click was over a moving picture.
    @Test
    public void aClickCountsOnlyForThePageItWasMadeOn() throws Exception {
        MainActivity a = start();
        call(a, "openSite", store(a).sites.get(0));
        call(a, "pressPage");
        assertEquals(call(a, "thisPage"), get(a, "clickedOnPage"));
        call(a, "openSite", store(a).sites.get(1));
        assertNotEquals(call(a, "thisPage"), get(a, "clickedOnPage"));
    }

    // Stars that shine keep to the open sky: not on or beside cards and words.
    @Test
    public void shiningStarsKeepToTheOpenSky() throws Exception {
        MainActivity a = start();
        HomeScreen home = get(a, "home");
        NightSky.Sky sky = get(home.view.getBackground(), "free");
        int open = 0, w = home.view.getWidth(), h = home.view.getHeight();
        assertTrue(w > 0 && h > 0);
        List<View> tiles = get(home, "tiles");
        for (View t : tiles) {
            int[] at = new int[2];
            t.getLocationInWindow(at);
            if (t.getHeight() > 0 && at[1] + t.getHeight() < h) assertFalse(sky.at(at[0] + t.getWidth() / 2f, at[1] + t.getHeight() / 2f));
        }
        for (int x = 0; x < w; x += w / 40) for (int y = 0; y < h; y += h / 30) if (sky.at(x, y)) open++;
        assertTrue("room to shine: " + open, open > 200);
    }

    // ------------------------------------------------------------ streams hidden in pictures (StreamEast's games)

    /** A piece hidden the way StreamEast does: a PNG whose pixels are "TIKTIKPX", a length, the piece (gzipped). Rows use all five filters. */
    private static byte[] wrap(byte[] piece, boolean gzip) throws Exception {
        byte[] inside = piece;
        if (gzip) {
            java.io.ByteArrayOutputStream g = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(g)) { z.write(piece); }
            inside = g.toByteArray();
        }
        int width = 61, stride = width * 3, need = 12 + inside.length, height = (need + stride - 1) / stride;
        byte[] px = new byte[height * stride];
        System.arraycopy("TIKTIKPX".getBytes("US-ASCII"), 0, px, 0, 8);
        px[8] = (byte) (inside.length >>> 24); px[9] = (byte) (inside.length >>> 16); px[10] = (byte) (inside.length >>> 8); px[11] = (byte) inside.length;
        System.arraycopy(inside, 0, px, 12, inside.length);
        byte[] rows = new byte[height * (stride + 1)];
        for (int y = 0; y < height; y++) {
            int filter = y % 5;
            rows[y * (stride + 1)] = (byte) filter;
            for (int i = 0; i < stride; i++) {
                int x = px[y * stride + i] & 255;
                int a = i >= 3 ? px[y * stride + i - 3] & 255 : 0, b = y > 0 ? px[(y - 1) * stride + i] & 255 : 0;
                int c = i >= 3 && y > 0 ? px[(y - 1) * stride + i - 3] & 255 : 0, f;
                switch (filter) {
                    case 1: f = x - a; break;
                    case 2: f = x - b; break;
                    case 3: f = x - (a + b) / 2; break;
                    case 4: { int pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c);
                        f = x - (pa <= pb && pa <= pc ? a : pb <= pc ? b : c); break; }
                    default: f = x;
                }
                rows[y * (stride + 1) + 1 + i] = (byte) f;
            }
        }
        java.util.zip.Deflater d = new java.util.zip.Deflater();
        d.setInput(rows);
        d.finish();
        java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) z.write(buf, 0, d.deflate(buf));
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        png.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        byte[] ihdr = new byte[13];
        ihdr[2] = (byte) (width >> 8); ihdr[3] = (byte) width; ihdr[6] = (byte) (height >> 8); ihdr[7] = (byte) height;
        ihdr[8] = 8; ihdr[9] = 2;
        chunk(png, "IHDR", ihdr);
        chunk(png, "IDAT", z.toByteArray());
        chunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void chunk(java.io.ByteArrayOutputStream out, String kind, byte[] body) throws Exception {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        byte[] k = kind.getBytes("US-ASCII");
        crc.update(k); crc.update(body);
        for (int sh = 24; sh >= 0; sh -= 8) out.write(body.length >>> sh);
        out.write(k); out.write(body);
        for (int sh = 24; sh >= 0; sh -= 8) out.write((int) (crc.getValue() >>> sh));
    }

    private static byte[] piece(int n) {
        byte[] ts = new byte[n];
        new java.util.Random(7).nextBytes(ts);
        for (int i = 0; i < n; i += 188) ts[i] = 0x47;
        return ts;
    }

    @Test
    public void aPieceHiddenInAPictureComesOutWhole() throws Exception {
        byte[] ts = piece(40_000);
        assertTrue(java.util.Arrays.equals(ts, StreamUnwrap.unwrap(wrap(ts, true))));      // gzipped, rows of every filter
        assertTrue(java.util.Arrays.equals(ts, StreamUnwrap.unwrap(wrap(ts, false))));     // as it is
        assertNull(StreamUnwrap.unwrap(ts));                                              // not a picture
        byte[] other = wrap(ts, true);
        other[other.length / 2] ^= 0x55;                                                  // a broken picture: nothing, no crash
        StreamUnwrap.unwrap(other);
        assertNull(StreamUnwrap.unwrap(new byte[100]));
    }

    @Test
    public void thePlaylistPointsBackAtTheLittleServer() throws Exception {
        String master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1280x720\nq/720.m3u8\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"a/en.m3u8\"\n";
        String out = StreamUnwrap.pointedHere(master, "https://host.example/game/index.m3u8", 4242);
        assertTrue(out, out.contains("http://127.0.0.1:4242/list?u=https%3A%2F%2Fhost.example%2Fgame%2Fq%2F720.m3u8"));
        assertTrue(out, out.contains("URI=\"http://127.0.0.1:4242/list?u=https%3A%2F%2Fhost.example%2Fgame%2Fa%2Fen.m3u8\""));
        String media = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://keys.example/k\"\n#EXTINF:4.0,\n/p/1~tplv-x.image?s=1\n#EXT-X-ENDLIST\n";
        String m = StreamUnwrap.pointedHere(media, "https://host.example/game/q/720.m3u8", 4242);
        assertTrue(m, m.contains("http://127.0.0.1:4242/piece?u=https%3A%2F%2Fhost.example%2Fp%2F1%7Etplv-x.image%3Fs%3D1")
                || m.contains("http://127.0.0.1:4242/piece?u=https%3A%2F%2Fhost.example%2Fp%2F1~tplv-x.image%3Fs%3D1"));
        assertTrue(m, m.contains("URI=\"https://keys.example/k\""));                     // keys stay with their own server
        assertTrue(StreamUnwrap.looksLikeAPicture("https://p16.example.com/obj/abc~tplv-tiktokx-origin.image?x=1"));
        assertTrue(StreamUnwrap.looksLikeAPicture("https://x.example/a/b.PNG"));
        assertFalse(StreamUnwrap.looksLikeAPicture("https://x.example/a/seg-1.ts?token=1"));
    }

    @Test
    public void aStreamMadeOfPicturesIsPlayedThroughTheLittleServer() throws Exception {
        byte[] ts = piece(30_000);
        byte[] png = wrap(ts, true);
        java.util.concurrent.atomic.AtomicReference<String> referer = new java.util.concurrent.atomic.AtomicReference<>();
        java.net.ServerSocket site = new java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> {
            while (!site.isClosed()) {
                try (java.net.Socket c = site.accept()) {
                    java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), "ISO-8859-1"));
                    String first = in.readLine(), line, ref = null;
                    while ((line = in.readLine()) != null && !line.isEmpty()) if (line.toLowerCase().startsWith("referer:")) ref = line.substring(8).trim();
                    referer.compareAndSet(null, ref);
                    String path = first.split(" ")[1];
                    byte[] body;
                    String type = "application/octet-stream";
                    int status = 200;
                    if (path.endsWith("/game.m3u8")) { body = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nq/720.m3u8\n".getBytes(); type = "application/vnd.apple.mpegurl"; }
                    else if (path.endsWith("/720.m3u8")) { body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n/p/1~tplv-x.image\n#EXT-X-ENDLIST\n".getBytes(); type = "application/vnd.apple.mpegurl"; }
                    else if (path.endsWith("/plain.m3u8")) { body = "#EXTM3U\n#EXTINF:4.0,\nseg1.ts\n#EXT-X-ENDLIST\n".getBytes(); type = "application/vnd.apple.mpegurl"; }
                    else if (path.contains("tplv")) { body = png; type = "image/png"; }
                    else { body = new byte[0]; status = 404; }
                    java.io.OutputStream out = c.getOutputStream();
                    out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes());
                    out.write(body);
                    out.flush();
                } catch (Exception e) {
                    // closed at the end of the test
                }
            }
        });
        serving.setDaemon(true);
        serving.start();
        try {
            String host = "http://127.0.0.1:" + site.getLocalPort();
            java.util.Map<String, String> headers = new java.util.HashMap<>();
            headers.put("Referer", "https://streams.example/watch");
            StreamUnwrap u = StreamUnwrap.get();
            assertNull(u.check(host + "/plain.m3u8", headers, url -> null));                // ordinary pieces: as they are
            assertNull(u.check(host + "/video.mp4", headers, url -> null));
            String local = u.check(host + "/game.m3u8", headers, url -> "k=v");
            assertNotNull(local);
            assertTrue(local, local.startsWith("http://127.0.0.1:") && local.contains("/list?u="));
            assertEquals("https://streams.example/watch", referer.get());                     // the page's own headers went along
            String master = new String(Net.get(local, 100_000).body);
            String quality = master.split("\n")[master.split("\n").length - 1];
            String list = new String(Net.get(quality, 100_000).body);
            String pieceAddress = null;
            for (String l : list.split("\n")) if (l.startsWith("http://127.0.0.1")) pieceAddress = l;
            assertNotNull(list, pieceAddress);
            assertTrue(java.util.Arrays.equals(ts, Net.get(pieceAddress, 1_000_000).body));  // the piece, unwrapped
        } finally {
            site.close();
        }
    }

    // ------------------------------------------------------------ small boxes (2 GB, like the base onn 4K)

    private static void memory(long total) {
        android.app.ActivityManager am = (android.app.ActivityManager) RuntimeEnvironment.getApplication()
                .getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        m.totalMem = total;
        m.availMem = total / 3;
        org.robolectric.Shadows.shadowOf(am).setMemoryInfo(m);
    }

    @Test
    public void aSmallBoxWorksTheLightWay() throws Exception {
        memory(1_950_000_000L);                                 // a 2 GB box
        MainActivity a = start();
        assertTrue(Device.small);
        Browser b = get(a, "browser");
        b.prepare();
        assertNull(get(b, "spare"));                            // no page kept ready
        Icons icons = get(a, "icons");
        android.util.LruCache<?, ?> kept = get(icons, "memory");
        assertEquals(20, kept.maxSize());
        assertTrue(tileNames(a).contains("kisskh"));            // the same app otherwise
    }

    @Test
    public void aBiggerBoxKeepsAPageReady() throws Exception {
        memory(2_850_000_000L);                                 // a 3 GB box (onn 4K Pro)
        MainActivity a = start();
        assertFalse(Device.small);
        Browser b = get(a, "browser");
        b.prepare();
        assertNotNull(get(b, "spare"));
    }

    @Test
    public void aPageClosedForMemoryWhileAwayOpensAgainOnReturn() throws Exception {
        org.robolectric.android.controller.ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = c.get();
        idle();
        call(a, "openSite", store(a).find("kisskh"));
        c.pause().stop();                                       // the viewer opened another app
        idle();
        Browser b = get(a, "browser");
        Object listener = get(b, "listener");
        Method crashed = listener.getClass().getDeclaredMethod("onPageCrashed", String.class, boolean.class);
        crashed.setAccessible(true);
        crashed.invoke(listener, "https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", false);   // Android took its memory
        idle();
        assertFalse((Boolean) get(a, "browsing"));
        assertEquals("https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", get(a, "reopenWhenBack"));
        c.start().resume();                                     // back in KTV
        idle();
        assertTrue((Boolean) get(a, "browsing"));
        assertNull(get(a, "reopenWhenBack"));
    }

    @Test
    public void onASmallBoxAPageClosedForMemoryIsntOpenedAgain() throws Exception {
        memory(1_950_000_000L);
        org.robolectric.android.controller.ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = c.get();
        idle();
        Object listener = get(get(a, "browser"), "listener");
        Method crashed = listener.getClass().getDeclaredMethod("onPageCrashed", String.class, boolean.class);
        crashed.setAccessible(true);
        // In front: My Websites, with a word why.
        call(a, "openSite", store(a).find("kisskh"));
        crashed.invoke(listener, "https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", false);
        idle();
        assertFalse((Boolean) get(a, "browsing"));
        // Away: nothing opens on return either; a word why.
        call(a, "openSite", store(a).find("kisskh"));
        c.pause().stop();
        idle();
        crashed.invoke(listener, "https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", false);
        idle();
        assertNull(get(a, "reopenWhenBack"));
        assertEquals("kisskh.co", get(a, "closedWhileAway"));
        c.start().resume();
        idle();
        assertFalse((Boolean) get(a, "browsing"));
        assertNull(get(a, "closedWhileAway"));
    }

    @Test
    public void movingOnMyWebsitesIsHeardButNotAtTheEndOfARowNorWhenSwitchedOff() throws Exception {
        MainActivity a = start();
        android.media.SoundPool pool = get(get(a, "sounds"), "pool");
        org.robolectric.shadows.ShadowSoundPool heard = org.robolectric.Shadows.shadowOf(pool);
        heard.notifyResourceLoaded(R.raw.tick, true);
        idle();
        ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500));
        press(a, KeyEvent.KEYCODE_DPAD_LEFT);                    // the first tile: nothing there
        assertFalse(heard.wasResourcePlayed(R.raw.tick));
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(heard.wasResourcePlayed(R.raw.tick));
        heard.clearPlayed();
        ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500));
        press(a, KeyEvent.KEYCODE_DPAD_UP);                      // the search box
        assertTrue(heard.wasResourcePlayed(R.raw.tick));
        heard.clearPlayed();
        prefs().edit().putBoolean("moveSound", false).commit();
        ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500));
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(heard.wasResourcePlayed(R.raw.tick));
        // Settings: each press the next loudness, and heard at once; round to Off again.
        call(a, "showSettings");
        for (String next : new String[]{"Soft", "Medium", "Loud", "Off"}) {
            heard.clearPlayed();
            ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500));
            View row = null;
            for (String now : Sounds.LEVELS) if (row == null) row = findRow(overlays(a).top().root, "Sound when moving", now);
            assertNotNull(top(a), row);
            row.performClick();
            idle();
            assertNotNull(next + " in: " + top(a), findRow(overlays(a).top().root, "Sound when moving", next));
            assertEquals(next, !next.equals("Off"), heard.wasResourcePlayed(R.raw.tick));
        }
    }

    /** The settings row with this name and value. */
    private static View findRow(View v, String name, String value) {
        if (v.isClickable() && v.hasOnClickListeners()) {
            StringBuilder b = new StringBuilder();
            words(v, b);
            return b.indexOf(name) >= 0 && b.indexOf(value) >= 0 ? v : null;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = findRow(((ViewGroup) v).getChildAt(i), name, value);
            if (f != null) return f;
        }
        return null;
    }

    // ------------------------------------------------------------ updates

    @Test
    public void anUpdateIsHandedToAndroidsInstallerWhichAsksTheViewer() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        java.io.File apk = new java.io.File(c.getCacheDir(), "ktv-update.apk");
        java.nio.file.Files.write(apk.toPath(), new byte[4096]);
        Updater.install(c, apk);
        android.content.pm.PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        assertEquals(1, pi.getAllSessions().size());               // (written and committed)
        // Android answers "the viewer must confirm": its own screen opens.
        android.content.Intent confirm = new android.content.Intent("android.content.pm.action.CONFIRM_INSTALL");
        android.content.Intent answer = new android.content.Intent(Updater.ACTION_STATUS)
                .putExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(android.content.Intent.EXTRA_INTENT, confirm);
        new UpdateReceiver().onReceive(c, answer);
        android.content.Intent started = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
        assertNotNull(started);
        assertEquals("android.content.pm.action.CONFIRM_INSTALL", started.getAction());
    }

    @Test
    public void aNewerKtvIsOfferedAndAsksForTheInstallSettingFirst() throws Exception {
        MainActivity a = start();
        Updater.Release r = Updater.parse("{\"versionCode\": 999, \"versionName\": \"9.9\", \"apk\": \"https://example.com/KTV.apk\", \"notes\": \"Test notes.\"}");
        assertNotNull(r);
        call(a, "offerUpdate", r);
        assertTrue(top(a), top(a).contains("A new KTV is ready") && top(a).contains("KTV 9.9") && top(a).contains("Test notes."));
        choose(a, "Update now");
        assertTrue(top(a), top(a).contains("Allow KTV to update itself"));   // (the TV doesn't allow it yet)
        choose(a, "Open the TV's settings");
        assertNotNull(get(a, "waitingRelease"));
    }

    private static Updater.Release release(int code, String name) {
        return Updater.parse("{\"versionCode\": " + code + ", \"versionName\": \"" + name + "\", \"apk\": \"https://example.com/KTV.apk\"}");
    }

    private static void later(int ms) {
        ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    @Test
    public void aNewerKtvIsAskedAboutByItselfOnceADay() throws Exception {
        MainActivity a = start();
        call(a, "updateRead", release(999, "9.9"), 1L, false);
        assertFalse("not under the last key", overlays(a).any());
        later(2000);
        assertTrue(top(a), top(a).contains("A new KTV is ready") && top(a).contains("Update now") && top(a).contains("Skip this version"));
        choose(a, "Remind me tomorrow");
        assertFalse(overlays(a).any());
        call(a, "offerWaiting");
        later(2000);
        assertFalse("asked again the same day", overlays(a).any());
        prefs().edit().remove("movesAsked").commit();           // the next day
        call(a, "offerWaiting");
        later(2000);
        assertTrue(top(a), top(a).contains("KTV 9.9"));
    }

    @Test
    public void aSkippedKtvIsntAskedAboutAgainButTheNextOneIs() throws Exception {
        MainActivity a = start();
        call(a, "updateRead", release(998, "9.8"), 1L, false);
        later(2000);
        choose(a, "Skip this version");
        prefs().edit().remove("movesAsked").commit();
        call(a, "updateRead", release(998, "9.8"), 1L, false);
        later(2000);
        assertFalse(top(a), overlays(a).any());
        call(a, "updateRead", release(998, "9.8"), 1L, true);    // from Settings: still there
        assertTrue(top(a), top(a).contains("KTV 9.8"));
        choose(a, "Remind me tomorrow");
        call(a, "updateRead", release(999, "9.9"), 1L, false);
        later(2000);
        assertTrue(top(a), top(a).contains("KTV 9.9"));
    }

    @Test
    public void anUpdateFoundWhileAWebsiteIsOpenIsAskedAboutBackOnMyWebsites() throws Exception {
        MainActivity a = start();
        set(a, "browsing", true);
        call(a, "updateRead", release(999, "9.9"), android.os.SystemClock.elapsedRealtime(), false);
        later(2000);
        assertFalse("over a website", overlays(a).any());
        set(a, "browsing", false);
        call(a, "checkForUpdate", false);
        later(2000);
        assertTrue(top(a), top(a).contains("A new KTV is ready"));
    }

    @Test
    public void aLookThatFailedDoesntCountAndIsntCalledUpToDate() throws Exception {
        MainActivity a = start();
        call(a, "updateRead", null, 5L, false);
        assertEquals(0L, (long) (Long) get(a, "updateReadAt"));
        call(a, "updateRead", null, 5L, true);
        Object toaster = get(a, "toaster");
        TextView said = get(toaster, "text");
        assertTrue(said.getText().toString(), said.getText().toString().startsWith("Couldn't check for updates"));
        call(a, "updateRead", release(1, "0.1"), 5L, false);
        assertEquals(5L, (long) (Long) get(a, "updateReadAt"));
        assertNull(get(a, "newer"));
    }

    // The TV's setting opened as a panel at the side: KTV was never stopped, only paused, and the update didn't go on.
    @Test
    public void backFromAllowingInstallsTheUpdateGoesOnEvenIfKtvStayedInView() throws Exception {
        org.robolectric.android.controller.ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = c.get();
        idle();
        set(a, "waitingRelease", release(999, "9.9"));
        c.pause();
        c.resume();
        assertNotNull("not allowed yet: it goes on waiting", get(a, "waitingRelease"));
        c.pause();
        org.robolectric.Shadows.shadowOf(a.getPackageManager()).setCanRequestPackageInstalls(true);
        try {
            c.resume();
            assertNull(get(a, "waitingRelease"));
            assertTrue((boolean) (Boolean) get(a, "updating"));
        } finally {                                              // (it would stay allowed for the next checks)
            org.robolectric.Shadows.shadowOf(a.getPackageManager()).setCanRequestPackageInstalls(false);
        }
    }

    @Test
    public void updateFilesThatDontReadRightAreIgnored() {
        assertNull(Updater.parse("{\"versionCode\": 24, \"versionName\": \"2.22\", \"apk\": \"\"}"));
        assertNull(Updater.parse("{\"versionCode\": 24, \"versionName\": \"2.22\", \"apk\": \"http://example.com/a.apk\"}"));
        assertNull(Updater.parse("{\"versionName\": \"2.22\", \"apk\": \"https://example.com/a.apk\"}"));
        assertNull(Updater.parse("<html>404</html>"));
        assertNotNull(Updater.parse("{\"versionCode\": 24, \"versionName\": \"2.22\", \"apk\": \"https://example.com/a.apk\"}"));
    }

    // ------------------------------------------------------------ watching

    @Test
    public void thePageMovingOnFromFullScreenCarriesOnButNotAfterTheViewerLeft() throws Exception {
        MainActivity a = start();
        long now = android.os.SystemClock.uptimeMillis();
        // An episode ended by itself (full screen ended, the viewer didn't leave it): the next page carries on.
        set(a, "fullEndedAt", now - 2000);
        set(a, "viewerLeftFullAt", now - 600000);
        call(a, "carryOnIfWatching");
        assertTrue((Boolean) call(a, "carrying", android.os.SystemClock.uptimeMillis()));
        // The viewer pressed Back out of full screen meanwhile: no.
        set(a, "viewerLeftFullAt", android.os.SystemClock.uptimeMillis() + 1);
        assertFalse((Boolean) call(a, "carrying", android.os.SystemClock.uptimeMillis() + 2));
        // The viewer left full screen, then the page moved on: no carrying on.
        set(a, "nextAt", 0L);
        long t = android.os.SystemClock.uptimeMillis();
        set(a, "viewerLeftFullAt", t);
        set(a, "fullEndedAt", t + 500);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        call(a, "carryOnIfWatching");
        assertFalse((Boolean) call(a, "carrying", android.os.SystemClock.uptimeMillis()));
        // 30 s later it's over anyway.
        set(a, "fullEndedAt", android.os.SystemClock.uptimeMillis() - 1000);
        set(a, "viewerLeftFullAt", 0L);
        call(a, "carryOnIfWatching");
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31));
        assertFalse((Boolean) call(a, "carrying", android.os.SystemClock.uptimeMillis()));
    }

    @Test
    public void aFrozenVideoIsNudgedThenReloadedThenLeftAlone() throws Exception {
        MainActivity a = start();
        JSONObject playing = new JSONObject().put("found", true).put("playing", true).put("length", 3000);
        call(a, "checkStuck", new JSONObject(playing.toString()).put("time", 100));
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
        call(a, "checkStuck", new JSONObject(playing.toString()).put("time", 110));     // it plays
        for (int i = 0; i < 2; i++) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
            call(a, "checkStuck", new JSONObject(playing.toString()).put("time", 110));
        }
        assertEquals(1, (int) (Integer) get(a, "stuckTries"));  // 20 s without moving: the nudge
        for (int i = 0; i < 2; i++) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
            call(a, "checkStuck", new JSONObject(playing.toString()).put("time", 110));
        }
        assertEquals(2, (int) (Integer) get(a, "stuckTries"));  // still: the page again
        for (int i = 0; i < 6; i++) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
            call(a, "checkStuck", new JSONObject(playing.toString()).put("time", 110));
        }
        assertEquals(2, (int) (Integer) get(a, "stuckTries"));  // twice at most
    }

    @Test
    public void aStreamThatIsSlowToStartIsLeftAlone() throws Exception {
        MainActivity a = start();
        JSONObject waiting = new JSONObject().put("found", true).put("playing", true).put("live", true).put("time", 0);
        for (int i = 0; i < 8; i++) {
            call(a, "checkStuck", waiting);
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
        }
        assertEquals(0, (int) (Integer) get(a, "stuckTries"));
        assertTrue("noticed", (boolean) (Boolean) get(a, "saidWaiting"));
    }

    // ------------------------------------------------------------ the TV player's stream (the Apple TV's issues)

    private static Streams.Stream seen(Streams streams, String url) {
        streams.look(android.net.Uri.parse(url), new java.util.HashMap<>());
        return streams.best();
    }

    @Test
    public void anotherShowsPageDoesntGetTheLastShowsStream() throws Exception {
        // kisskh moves from one show to the next without a new page (the Apple TV's 1.9.8).
        Streams streams = new Streams();
        Streams.Stream a = seen(streams, "https://cdn.example/showA/index.m3u8");
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60));
        streams.addressChanged();
        assertNull(streams.best());
        JSONObject empty = new JSONObject().put("found", true).put("empty", true).put("src", "");
        assertNull(MainActivity.pickStream(empty, streams.best(), streams.earlier(), "https://kisskh.example/B"));
        // A player that keeps playing through the address change still has its stream.
        JSONObject playing = new JSONObject().put("found", true).put("playing", true).put("src", "");
        assertEquals(a, MainActivity.pickStream(playing, streams.best(), streams.earlier(), "https://kisskh.example/B"));
        // The new show's own stream, once it comes, is the one (even a few seconds after the last).
        Streams.Stream b = seen(streams, "https://cdn.example/showB/index.m3u8");
        assertEquals("https://cdn.example/showB/index.m3u8", b.uri.toString());
        assertEquals(b, MainActivity.pickStream(playing, streams.best(), streams.earlier(), "https://kisskh.example/B"));
        // What came just before the address changed is the new address's, and stays.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        streams.addressChanged();
        assertEquals(b, streams.best());
        // A whole new page forgets both.
        streams.clear();
        assertNull(streams.best());
        assertNull(streams.earlier());
    }

    @Test
    public void thePagesOwnVideoAddressBeatsAClipSeenAndAdLayersTakeTheirClips() throws Exception {
        Streams streams = new Streams();
        Streams.Stream ad = seen(streams, "https://subduepaler.example/lp/v/ad.mp4");
        JSONObject own = new JSONObject().put("found", true).put("playing", true).put("src", "https://video.example/film.mp4");
        Streams.Stream picked = MainActivity.pickStream(own, ad, null, "https://site.example/watch/1");
        assertEquals("https://video.example/film.mp4", picked.uri.toString());
        assertEquals("https://site.example/watch/1", picked.headers.get("Referer"));
        assertFalse(picked.playlist);
        JSONObject hls = new JSONObject().put("found", true).put("playing", true).put("src", "https://video.example/live/index.m3u8?t=1");
        assertTrue(MainActivity.pickStream(hls, null, null, "https://site.example/").playlist);
        // The same address as the stream seen: that one, with the headers it was asked with.
        JSONObject same = new JSONObject().put("found", true).put("src", "https://subduepaler.example/lp/v/ad.mp4");
        assertEquals(ad, MainActivity.pickStream(same, ad, null, "https://site.example/"));
        // Ad layers taken away: a clip seen may have been theirs; a playlist stays.
        streams.forgetClips();
        assertNull(streams.best());
        Streams.Stream game = seen(streams, "https://hs.example/q/index.m3u8");
        streams.forgetClips();
        assertEquals(game, streams.best());
    }

    @Test
    public void aTvPlayerStreamThatNeverStartsSaysSoInsteadOfSpinning() throws Exception {
        MainActivity a = start();
        Streams.Stream s = new Streams.Stream();
        s.uri = android.net.Uri.parse("https://stuck.example/never/index.m3u8");
        s.playlist = true;
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(a, s.uri, new java.util.HashMap<>()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, -1));     // never ready, no error
        String[] problem = {null};
        boolean[] closed = {false};
        TvPlayer player = new TvPlayer(a, s, 0, p -> { closed[0] = true; problem[0] = p; });
        ((Overlays) get(a, "overlays")).show(player);
        idle();
        android.view.SurfaceView surface = (android.view.SurfaceView) get(player, "surface");
        player.surfaceCreated(surface.getHolder());
        ShadowSystemClock.advanceBy(Duration.ofSeconds(20));
        idle();
        assertFalse("still trying at 20 s", closed[0]);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        idle();
        assertTrue("given up after 30 s", closed[0]);
        assertNotNull(problem[0]);
    }

    // ------------------------------------------------------------ 2.29: offline, skipping, the screen saver

    private static void later(long ms) {
        ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    @Test
    public void aPageThatFailedWhileOfflineOpensByItselfWhenTheInternetIsBack() throws Exception {
        MainActivity a = start();
        call(a, "openSite", store(a).find("kisskh"));
        android.net.ConnectivityManager cm = a.getSystemService(android.net.ConnectivityManager.class);
        org.robolectric.shadows.ShadowConnectivityManager net = org.robolectric.Shadows.shadowOf(cm);
        net.setDefaultNetworkActive(false);                         // the TV has just woken up: no Wi-Fi yet
        Browser b = get(a, "browser");
        Object listener = get(b, "listener");
        Method error = listener.getClass().getDeclaredMethod("onError", String.class, String.class, boolean.class, boolean.class);
        error.setAccessible(true);
        String url = "https://kisskh.co/Drama/X/Episode-2?id=1&ep=2";
        error.invoke(listener, url, "The TV couldn't reach the website.", true, true);
        idle();
        assertTrue(top(a), top(a).contains("The TV is offline"));     // not kisskh's other address: it would fail too
        assertFalse(top(a), top(a).contains("older http"));
        later(5000);
        assertTrue("still waiting", overlays(a).any());
        // Back on the Wi-Fi, and Android has checked the internet answers.
        net.setDefaultNetworkActive(true);
        android.net.NetworkCapabilities caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        android.net.Network wifi = cm.getActiveNetwork();
        for (android.net.ConnectivityManager.NetworkCallback cb : net.getNetworkCallbacks()) cb.onCapabilitiesChanged(wifi, caps);
        later(2000);
        assertFalse("the message went by itself: " + top(a), overlays(a).any());
        android.webkit.WebView page = get(b, "webView");
        assertEquals(url, org.robolectric.Shadows.shadowOf(page).getLastLoadedUrl());
        assertTrue("stopped listening", net.getNetworkCallbacks().isEmpty());
    }

    @Test
    public void closingTheOfflineMessageStopsWaitingForTheInternet() throws Exception {
        MainActivity a = start();
        call(a, "openSite", store(a).find("kisskh"));
        org.robolectric.shadows.ShadowConnectivityManager net =
                org.robolectric.Shadows.shadowOf(a.getSystemService(android.net.ConnectivityManager.class));
        net.setDefaultNetworkActive(false);
        Object listener = get(get(a, "browser"), "listener");
        Method error = listener.getClass().getDeclaredMethod("onError", String.class, String.class, boolean.class, boolean.class);
        error.setAccessible(true);
        error.invoke(listener, "https://kisskh.co/", "x", true, true);
        idle();
        assertFalse(net.getNetworkCallbacks().isEmpty());
        choose(a, "My Websites");
        assertTrue("stopped listening", net.getNetworkCallbacks().isEmpty());
        assertFalse((Boolean) get(a, "browsing"));
    }

    @Test
    public void quickSkipsAndAHeldArrowAddUpToOneJump() {
        List<Integer> jumps = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        Skips s = new Skips(jumps::add, (seconds, label) -> shown.add(label));
        s.press(1, 0);
        assertEquals(java.util.Arrays.asList(10), jumps);           // one press: at once, as before
        later(200);
        s.press(1, 0);
        later(200);
        s.press(1, 0);
        assertEquals(java.util.Arrays.asList(10), jumps);           // two more soon after: gathered...
        assertEquals("+20 seconds", shown.get(shown.size() - 1));
        later(500);
        assertEquals(java.util.Arrays.asList(10, 20), jumps);       // ...and one jump for both
        later(2000);
        s.press(-1, 0);                                             // Left held for 5 s (the key repeats every 50 ms)
        for (int r = 1; r <= 100; r++) {
            later(50);
            s.press(-1, r);
        }
        assertEquals(3, jumps.size());                              // nothing more while it's held
        later(500);
        assertEquals(4, jumps.size());                              // one jump when it's let go
        assertEquals(-10, (int) jumps.get(2));
        assertTrue("held for 5 s: minutes back, " + jumps.get(3), jumps.get(3) <= -300);
        assertEquals("\u22127:20 minutes", shown.get(shown.size() - 1));
        // Right after Left cancels out: no jump at all.
        later(2000);
        s.press(1, 0);
        later(100);
        s.press(1, 0);
        later(100);
        s.press(-1, 0);
        later(1000);
        assertEquals(5, jumps.size());
        assertEquals("+10 seconds", Skips.label(10));
        assertEquals("\u22121 minute", Skips.label(-60));
        assertEquals("+1:30 minutes", Skips.label(90));
    }

    @Test
    public void aPausedTvPlayerLetsTheScreenSaverCome() throws Exception {
        MainActivity a = start();
        Streams.Stream s = new Streams.Stream();
        s.uri = android.net.Uri.parse("https://video.example/film.mp4");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(a, s.uri, new java.util.HashMap<>()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(600000, 0));
        TvPlayer player = new TvPlayer(a, s, 0, p -> { });
        ((Overlays) get(a, "overlays")).show(player);
        idle();
        android.view.SurfaceView surface = get(player, "surface");
        player.surfaceCreated(surface.getHolder());
        later(100);
        assertTrue("playing: no screen saver", surface.getKeepScreenOn());
        player.pause();
        assertFalse("paused: the screen saver may come", surface.getKeepScreenOn());
        player.play();
        assertTrue(surface.getKeepScreenOn());
        // Google Assistant listening (a short sound of its own): paused, then on again by itself.
        android.media.AudioManager audio = a.getSystemService(android.media.AudioManager.class);
        org.robolectric.shadows.ShadowAudioManager.AudioFocusRequest asked = org.robolectric.Shadows.shadowOf(audio).getLastAudioFocusRequest();
        assertNotNull("the TV player asks for the sound", asked);
        android.media.MediaPlayer mp = get(player, "player");
        asked.listener.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        idle();
        assertFalse("paused while the Assistant listens", mp.isPlaying());
        asked.listener.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_GAIN);
        idle();
        assertTrue("on again after", mp.isPlaying());
        // Another app playing for good: paused, and it stays paused.
        asked.listener.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_LOSS);
        idle();
        assertFalse(mp.isPlaying());
        asked.listener.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_GAIN);
        idle();
        assertFalse("not started again by itself", mp.isPlaying());
    }

    @Test
    public void threeHoursWithoutAButtonPausesAndAsksStillWatching() throws Exception {
        MainActivity a = start();
        Streams.Stream s = new Streams.Stream();
        s.uri = android.net.Uri.parse("https://video.example/series-ep7.mp4");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(a, s.uri, new java.util.HashMap<>()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(3600000, 0));
        TvPlayer player = new TvPlayer(a, s, 0, p -> { });
        overlays(a).show(player);
        idle();
        android.view.SurfaceView surface = get(player, "surface");
        player.surfaceCreated(surface.getHolder());
        later(100);
        android.media.MediaPlayer mp = get(player, "player");
        assertTrue(mp.isPlaying());
        long now = android.os.SystemClock.uptimeMillis();
        set(a, "lastActive", now - MainActivity.STILL_WATCHING_MS + 60000);    // 2 h 59 min: nothing yet
        call(a, "refreshMedia");
        assertTrue(mp.isPlaying());
        set(a, "lastActive", now - MainActivity.STILL_WATCHING_MS - 1000);     // 3 hours
        call(a, "refreshMedia");
        assertFalse("paused", mp.isPlaying());
        assertFalse("the screen saver may come", surface.getKeepScreenOn());
        StringBuilder b = new StringBuilder();
        words(player.root, b);
        assertTrue(b.toString(), b.toString().contains("Still watching? Press OK"));
        press(a, KeyEvent.KEYCODE_DPAD_CENTER);                                    // OK: on it goes
        later(600);
        assertTrue("OK carries on", mp.isPlaying());
        // Turned off in Settings: never asks.
        store(a).set("stillWatching", false);
        set(a, "lastActive", android.os.SystemClock.uptimeMillis() - MainActivity.STILL_WATCHING_MS - 1000);
        call(a, "refreshMedia");
        assertTrue(mp.isPlaying());
    }

    // ------------------------------------------------------------ 2.30: a moved site, asked when its tile is clicked

    @Test
    public void clickingATileWhoseSiteMovedOnTheListAsksFirst() throws Exception {
        prefs().edit().putString("sites", "[{\"name\":\"CrackStreams\",\"url\":\"https://crackstreams.mx/\"}]").commit();
        MainActivity a = start();
        overlays(a).closeAll();                                 // (My Websites' own question, if it came)
        prefs().edit().remove("movesAsked").commit();
        Site cs = tile(a, "crackstreams");
        call(a, "openSite", cs);
        String sheet = top(a);
        assertTrue(sheet, sheet.contains("CrackStreams has a new address") && sheet.contains("crackstreams.mx")
                && sheet.contains("crackstreams.fi"));
        assertFalse("nothing opened yet", (Boolean) get(a, "browsing"));
        choose(a, "Open the new address");
        assertTrue((Boolean) get(a, "browsing"));
        assertEquals("crackstreams.fi", cs.host());
        android.webkit.WebView page = get(get(a, "browser"), "webView");
        assertTrue(org.robolectric.Shadows.shadowOf(page).getLastLoadedUrl(), org.robolectric.Shadows.shadowOf(page).getLastLoadedUrl().contains("crackstreams.fi"));
    }

    @Test
    public void theOldAddressChosenOnClickIsntAskedAgainThatDay() throws Exception {
        prefs().edit().putString("sites", "[{\"name\":\"CrackStreams\",\"url\":\"https://crackstreams.mx/\"}]").commit();
        MainActivity a = start();
        overlays(a).closeAll();
        prefs().edit().remove("movesAsked").commit();
        Site cs = tile(a, "crackstreams");
        call(a, "openSite", cs);
        choose(a, "Open the old address");
        assertTrue((Boolean) get(a, "browsing"));
        assertEquals("crackstreams.mx", cs.host());
        call(a, "goHome");
        overlays(a).closeAll();
        call(a, "openSite", cs);
        assertFalse("asked once today: " + top(a), overlays(a).any());
        assertTrue((Boolean) get(a, "browsing"));
    }

    @Test
    public void aListChangedOnGitHubWhileTheTileOpensAsksOverThePage() throws Exception {
        MainActivity a = start();
        overlays(a).closeAll();
        prefs().edit().remove("movesAsked").commit();
        Site cs = tile(a, "crackstreams");
        call(a, "openTile", cs);                                // opened at crackstreams.fi, the list's address
        assertFalse(overlays(a).any());
        String newer = "{\"version\":1,\"sites\":["
                + "{\"id\":\"crackstreams\",\"name\":\"CrackStreams\",\"address\":\"https://crackstreams.gy\"},"
                + "{\"id\":\"flixtor\",\"name\":\"FlixTor\",\"address\":\"https://flixtor.to\"},"
                + "{\"id\":\"kisskh\",\"name\":\"kisskh\",\"address\":\"https://kisskh.co\",\"also\":[\"https://kisskh.la\"]},"
                + "{\"id\":\"ppv\",\"name\":\"PPV\",\"address\":\"https://ppv.st\"}]}";
        Browser b = get(a, "browser");
        org.robolectric.Shadows.shadowOf((android.webkit.WebView) get(b, "webView")).pushEntryToHistory("https://crackstreams.fi/");
        call(a, "listReadOnOpen", cs, newer);
        String sheet = top(a);
        assertTrue(sheet, sheet.contains("CrackStreams has a new address") && sheet.contains("crackstreams.gy"));
        choose(a, "Go to the new address");
        assertEquals("crackstreams.gy", cs.host());
        android.webkit.WebView page = get(b, "webView");
        assertTrue(org.robolectric.Shadows.shadowOf(page).getLastLoadedUrl().contains("crackstreams.gy"));
        // The same list again (read later): nothing new, nothing asked.
        call(a, "listReadOnOpen", cs, newer);
        assertFalse(overlays(a).any());
    }

    // Seen 2026-12-14: Up and Down sometimes "slip" past the player. A slow press, or a release that came late
    // over the remote's radio, moved the pointer a little instead of jumping; and a jump from below onto a player
    // left the pointer on its progress bar.
    private static void arrow(MainActivity a, int code, long heldMs, long deliveredAfterMs) {
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0));
        later(deliveredAfterMs);
        a.dispatchKeyEvent(new KeyEvent(down, down + heldMs, KeyEvent.ACTION_UP, code, 0));
        idle();
    }

    @Test
    public void aSlowPressOfAnArrowIsStillAJumpNotASlide() throws Exception {
        MainActivity a = start();
        call(a, "openSite", tile(a, "kisskh"));
        assertTrue((Boolean) get(a, "browsing"));
        assertFalse(top(a), overlays(a).any());
        set(a, "paintedAt", android.os.SystemClock.uptimeMillis());         // the page is on the screen
        call(a, "uncoverNow");
        // A held arrow asks for a frame after every frame. By default Robolectric moves its clock on at each frame, so
        // "wait 550 ms" would never end (it spun for a day once); paused, frames come only as the clock is moved on.
        // (Paused only now: the screen is laid out at a frame too, and the pointer stays inside the page's area. The
        // pointer's gliding isn't drawn then; its first nudge is, and that's enough to tell a hold.)
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        Pointer p = get(a, "pointer");
        p.moveTo(300, 200);
        assertEquals("the page's area is laid out", 200f, p.y(), 0.5f);
        // Held long enough to start moving...
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0));
        later(550);
        assertTrue((Boolean) get(a, "arrowMoving"));
        assertTrue("moving: " + p.y(), p.y() > 200.5f);
        // ...but let go before 0.7 s: a press after all. The pointer goes back, and jumps down from there. (Robolectric's
        // WebView has no size, so the jump itself isn't asked of the page here.)
        a.dispatchKeyEvent(new KeyEvent(down, down + 550, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0));
        idle();
        assertEquals("a slow press puts the pointer back", 200f, p.y(), 0.5f);
        assertFalse((Boolean) get(a, "arrowMoving"));
        // A quick press whose release came late over the remote's radio: the same.
        arrow(a, KeyEvent.KEYCODE_DPAD_DOWN, 150, 600);
        assertEquals(200f, p.y(), 0.5f);
        // Really held: the pointer moved and stays there (and jumps start from it from now on).
        arrow(a, KeyEvent.KEYCODE_DPAD_DOWN, 1200, 1200);
        assertTrue("held: " + p.y(), p.y() > 200.5f);
        // A quick press: no moving at all, a jump.
        float y = p.y();
        arrow(a, KeyEvent.KEYCODE_DPAD_DOWN, 120, 120);
        assertEquals(y, p.y(), 0.5f);
        assertFalse((Boolean) get(a, "arrowMoving"));
    }

    // ------------------------------------------------------------ smooth and quick (2.34)

    /** A site's page, open and painted, as big as the TV; the page scripts' answers are given by the check. */
    private static org.robolectric.shadows.ShadowWebView page(MainActivity a) throws Exception {
        call(a, "openSite", tile(a, "kisskh"));
        set(a, "paintedAt", android.os.SystemClock.uptimeMillis());
        call(a, "uncoverNow");
        later(1000);
        android.webkit.WebView w = get(get(a, "browser"), "webView");
        w.setRight(1920);                                                   // (layout() does nothing on this stand-in)
        w.setBottom(1080);
        return org.robolectric.Shadows.shadowOf(w);
    }

    /** The page answers the last script it was given. */
    private static void answer(org.robolectric.shadows.ShadowWebView page, String json) {
        android.webkit.ValueCallback<String> c = page.getLastEvaluatedJavascriptCallback();
        assertNotNull(c);
        c.onReceiveValue(json.startsWith("{") ? JSONObject.quote(json) : json);
    }

    private static final String POSTER = "{\"l\":0.25,\"t\":0.4,\"w\":0.15,\"h\":0.3,\"text\":\"A poster\",\"field\":false,"
            + "\"player\":false,\"px\":0.325,\"py\":0.55,\"probe\":{\"kind\":\"click\",\"href\":\"https://kisskh.co/a\"},"
            + "\"toX\":0,\"toY\":0.5,\"glide\":0}";

    @Test
    public void anArrowJumpsAsItGoesDownAndTheOutlineAndPageGlideThere() throws Exception {
        MainActivity a = start();
        org.robolectric.shadows.ShadowWebView page = page(a);
        Browser b = get(a, "browser");
        android.webkit.WebView w = get(b, "webView");
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0));
        String asked = page.getLastEvaluatedJavascript();                   // not only when the button comes up again
        assertTrue(asked, asked.contains(Scripts.GLIDE) && asked.contains("\"down\""));
        assertTrue(b.settling());
        answer(page, POSTER);
        Ring ring = get(a, "ring");
        assertTrue(ring.isOn());
        assertEquals(0.25f * 1920, ring.box().left, 1);
        assertEquals(0.7f * 1080, ring.box().bottom, 1);
        Pointer p = get(a, "pointer");
        assertEquals("a click lands there from now on", 0.325f * 1920, p.x(), 1);
        assertTrue("the page is on its way", b.settling());
        later(Browser.GLIDE_MS + 50);
        assertEquals("half a screen down", 540, w.getScrollY());
        a.dispatchKeyEvent(new KeyEvent(down, down + 90, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0));
        assertEquals("no second jump when it comes up", 0.325f * 1920, p.x(), 1);
    }

    @Test
    public void okDuringAGlideClicksWhenThePageHasArrived() throws Exception {
        MainActivity a = start();
        org.robolectric.shadows.ShadowWebView page = page(a);
        Browser b = get(a, "browser");
        android.webkit.WebView w = get(b, "webView");
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);         // (or the clock runs to the glide's end by itself)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);
        answer(page, POSTER);
        long clicked = get(a, "lastClick");
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        a.dispatchKeyEvent(new KeyEvent(down, down + 60, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        assertEquals("not clicked while things are still moving", clicked, (long) get(a, "lastClick"));
        answer(page, "\"0\"");                                              // (the answers before it have come)
        assertEquals("the glide ended at once", 540, w.getScrollY());
        answer(page, "\"0\"");                                              // the page doesn't know yet that it's there
        assertEquals(clicked, (long) get(a, "lastClick"));
        later(20);
        answer(page, "\"1\"");
        assertTrue("now it's clicked", (long) get(a, "lastClick") > clicked);
        later(200);
        assertNull("and let go", get(get(a, "pointer"), "touchView"));
    }

    @Test
    public void upAtTheTopOpensTheMenuWhenLetGoButNotWhenHeld() throws Exception {
        MainActivity a = start();
        org.robolectric.shadows.ShadowWebView page = page(a);
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        String end = "{\"none\":true,\"end\":true,\"glide\":0}", still = "{\"kind\":\"none\",\"canUp\":false,\"canDown\":true}";
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0));
        answer(page, end);
        answer(page, still);
        assertFalse("held perhaps: no menu yet", overlays(a).any());
        later(600);
        assertTrue((Boolean) get(a, "arrowMoving"));
        a.dispatchKeyEvent(new KeyEvent(down, down + 1200, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP, 0));
        assertFalse("held: the pointer moved, no menu", overlays(a).any());
        down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0));
        answer(page, end);
        answer(page, still);
        a.dispatchKeyEvent(new KeyEvent(down, down + 80, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP, 0));
        assertTrue("a press: the menu", top(a).contains("My Websites"));
    }

    @Test
    public void openingStaysUntilThePageHasDrawnSomething() throws Exception {
        MainActivity a = start();
        call(a, "openSite", tile(a, "kisskh"));
        Loading loading = get(a, "loading");
        assertTrue(loading.covering());
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);                               // nothing there yet: nothing happens
        assertTrue(loading.covering());
        org.robolectric.shadows.ShadowWebView page = org.robolectric.Shadows.shadowOf((android.webkit.WebView) get(get(a, "browser"), "webView"));
        set(a, "paintedAt", android.os.SystemClock.uptimeMillis());
        call(a, "uncover");
        answer(page, "0");                                                  // its first paint is an empty page
        assertTrue("an empty page isn't shown", loading.covering());
        press(a, KeyEvent.KEYCODE_DPAD_DOWN);                               // the viewer wants to see it
        assertFalse(loading.covering());
        // Nobody presses anything, and it never says it has drawn something: shown all the same after a while.
        call(a, "goHome");
        call(a, "openSite", tile(a, "crackstreams"));
        set(a, "paintedAt", android.os.SystemClock.uptimeMillis());
        call(a, "uncover");
        later(3000);
        assertTrue(loading.covering());
        later(7000);
        assertFalse(loading.covering());
    }

    @Test
    public void aClosedMenuIsGoneForTheButtonsAtOnceAndFromTheScreenAMomentLater() throws Exception {
        MainActivity a = start();
        call(a, "showSettings");
        Overlay menu = overlays(a).top();
        overlays(a).remove(menu);
        assertFalse(overlays(a).any());
        later(400);
        assertNull("off the screen", menu.root.getParent());
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("the arrows are My Websites' again", 1, ((HomeScreen) get(a, "home")).selected());
    }

    @Test
    public void quickPressesOnMyWebsitesDontJerkTheList() throws Exception {
        MainActivity a = start();
        for (int i = 0; i < 12; i++) store(a).sites.add(new Site("Site " + i, "https://site" + i + ".example/"));
        HomeScreen home = get(a, "home");
        home.show(store(a).sites, 0);
        later(1000);
        android.widget.ScrollView scroll = get(home, "scroll");
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);         // frames come as the clock moves, not all at once
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        int last = scroll.getScrollY(), steps = 0;
        for (int i = 0; i < 3; i++) {                                       // three quick presses, 100 ms apart
            home.move(0, 1);
            for (int k = 0; k < 6; k++) {
                later(16);
                int y = scroll.getScrollY();
                assertTrue("never back", y >= last);
                if (y > last) steps++;
                last = y;
            }
        }
        later(1000);
        assertTrue("it got there", scroll.getScrollY() >= last && scroll.getScrollY() > 0);
        assertTrue("in many small steps: " + steps, steps >= 8);
    }

    @Test
    public void aJumpOntoAPlayerLandsInItsMiddleWhereThePlayIs() {
        float w = 1920, h = 1080, edge = 80;
        // A player 1200 x 675 under a header, reached from the episode list below it (pointer at y 1000).
        float[] onPlayer = MainActivity.landing(360, 150, 1560, 825, 700, 1000, w, h, edge, true);
        assertEquals(960, onPlayer[0], 0.5f);
        assertEquals(487.5f, onPlayer[1], 0.5f);
        // A banner as big keeps the pointer's column and comes in from its edge (the next jump goes straight on).
        float[] onBanner = MainActivity.landing(0, 150, 1920, 825, 700, 1000, w, h, edge, false);
        assertEquals(700, onBanner[0], 0.5f);
        assertEquals(745, onBanner[1], 0.5f);
        // Something small: its middle, either way.
        float[] onLink = MainActivity.landing(100, 900, 300, 960, 700, 200, w, h, edge, false);
        assertEquals(200, onLink[0], 0.5f);
        assertEquals(930, onLink[1], 0.5f);
    }

    // Seen on the TV, 2026-12-13: on My Websites, the "Continue watching" heading was cut off at the top and a strip of
    // "Add a website" showed at the bottom. Rows now show whole, or not at all.
    private static void rowsWhole(HomeScreen home, String when) throws Exception {
        android.widget.ScrollView scroll = get(home, "scroll");
        android.widget.LinearLayout grid = get(home, "grid");
        int top = scroll.getScrollY(), bottom = top + scroll.getHeight(), some = 0;
        for (int i = 0; i < grid.getChildCount(); i++) {
            View v = grid.getChildAt(i);
            boolean heading = v instanceof TextView;                        // (without the empty space round them)
            int a = v.getTop() + (heading ? v.getPaddingTop() : Ui.px(scroll.getContext(), 3));
            int b = v.getBottom() - (heading ? v.getPaddingBottom() : Ui.px(scroll.getContext(), 8));
            boolean in = a >= top && b <= bottom, out = b <= top || a >= bottom || v.getAlpha() < 0.01f;   // (faded out)
            assertTrue(when + ": " + (heading ? ((TextView) v).getText() : "row " + i) + " cut (" + a + ".." + b
                    + " in " + top + ".." + bottom + ")", in || out);
            if (in) some++;
        }
        assertTrue(when + ": nothing shows", some > 0);
    }

    private static void scrolled(HomeScreen home) throws Exception {
        idle();                                                             // (the scroll is worked out after layout)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        idle();
        ((android.widget.ScrollView) get(home, "scroll")).computeScroll();  // the smooth scroll's end (as when drawn)
    }

    @Test
    public void myWebsitesShowsWholeRowsNotSlivers() throws Exception {
        MainActivity a = start();
        Watched w = get(a, "watched");
        w.note("https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", "Twinkling Watermelon Episode 2");
        HomeScreen home = get(a, "home");
        home.setWatched(w.all());
        home.show(store(a).sites, 0);                                       // as KTV starts: the first site chosen
        scrolled(home);
        android.widget.ScrollView scroll = get(home, "scroll");
        assertEquals("Continue watching and the first row of My Websites fit, unscrolled", 0, scroll.getScrollY());
        rowsWhole(home, "on the first site");
        home.move(0, 1);                                                    // down to "Add a website"
        scrolled(home);
        assertTrue("scrolled down", scroll.getScrollY() > 0);
        rowsWhole(home, "on Add a website");
        home.move(0, -1);                                                   // up: all of it is in view, so it stays
        scrolled(home);
        rowsWhole(home, "back up");
        home.move(0, -1);                                                   // Continue watching: the top again
        scrolled(home);
        assertEquals(0, scroll.getScrollY());
        rowsWhole(home, "on Continue watching");
        // Many sites: down the rows one by one, then back up.
        for (int i = 0; i < 9; i++) store(a).sites.add(new Site("Site " + i, "https://site" + i + ".example/"));
        home.show(store(a).sites, 0);
        scrolled(home);
        for (int i = 0; i < 4; i++) {
            home.move(0, 1);
            scrolled(home);
            rowsWhole(home, "down " + (i + 1));
        }
        for (int i = 0; i < 4; i++) {
            home.move(0, -1);
            scrolled(home);
            rowsWhole(home, "up " + (i + 1));
        }
    }

    // ------------------------------------------------------------ pictures and the video's own controls

    /** A stand-in for a moment of a show: sky, sun and hills, with some detail. */
    private static android.graphics.Bitmap scene() {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Frames.W, Frames.H, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas k = new android.graphics.Canvas(b);
        k.drawColor(0xFF3A6EA5);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(0xFFFFD27A);
        k.drawCircle(340, 90, 40, p);
        p.setColor(0xFF2E5B2E);
        k.drawRect(0, 180, Frames.W, Frames.H, p);
        p.setColor(0xFF1B2A1B);
        for (int x = 0; x < Frames.W; x += 60) k.drawRect(x, 150, x + 25, 200, p);
        return b;
    }

    private static android.graphics.Bitmap plain(int color) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Frames.W, Frames.H, android.graphics.Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        return b;
    }

    /** Waits (a little) for the frames' worker and its answer on the main thread. */
    private static void settle(java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            Thread.sleep(10);
            idle();
        }
    }

    @Test
    public void continueWatchingShowsAMomentOfTheShowAndForgetsItWithThePage() throws Exception {
        MainActivity a = start();
        Watched w = get(a, "watched");
        Frames f = get(a, "frames");
        String url = "https://kisskh.co/Drama/X/Episode-2?id=1&ep=2", other = "https://flixtor.to/watch/movie/1";
        w.note(url, "Twinkling Watermelon Episode 2");
        w.progress(url, 1200, 2880);
        w.note(other, "A Film");
        // Not worth showing: black (between scenes, a stream starting) or one colour (a loading screen).
        Boolean[] kept = new Boolean[1];
        f.offer(other, plain(0xFF000000), k -> kept[0] = k);
        settle(() -> kept[0] != null);
        assertFalse("a black picture isn't kept", kept[0]);
        kept[0] = null;
        f.offer(other, plain(0xFF6A6A70), k -> kept[0] = k);
        settle(() -> kept[0] != null);
        assertFalse("a picture all of one colour isn't kept", kept[0]);
        assertNull(f.get(other));
        kept[0] = null;
        f.offer(url, scene(), k -> kept[0] = k);
        settle(() -> kept[0] != null);
        assertTrue("a moment of a show is kept", kept[0]);
        call(a, "showWatched");
        HomeScreen home = get(a, "home");
        List<View> tiles = get(home, "tiles");
        Object kisskh = tiles.get(1).getTag(), film = tiles.get(0).getTag();       // the newest first: the film
        assertTrue("the show's tile shows its picture", (Boolean) get(kisskh, "framed"));
        assertFalse("a page with no picture keeps the website's card", (Boolean) get(film, "framed"));
        // On the TV's storage: still there after KTV starts again, gone with the page.
        java.io.File dir = new java.io.File(a.getFilesDir(), "frames");
        settle(() -> dir.list() != null && dir.list().length == 1);
        assertEquals(1, dir.list().length);
        Frames again = new Frames(a);
        boolean[] loaded = new boolean[1];
        again.load(java.util.Arrays.asList(url, other), () -> loaded[0] = true);
        settle(() -> loaded[0]);
        assertNotNull("read back after a restart", again.get(url));
        w.remove(url);
        call(a, "showWatched");
        settle(() -> dir.list().length == 0);
        assertEquals("the picture goes with its page", 0, dir.list().length);
        assertNull(f.get(url));
    }

    @Test
    public void aPictureDrawnByThePageIsKeptLikeOneFromTheScreen() throws Exception {
        MainActivity a = start();
        Frames f = get(a, "frames");
        java.io.ByteArrayOutputStream jpeg = new java.io.ByteArrayOutputStream();
        scene().compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, jpeg);
        String data = "data:image/jpeg;base64," + android.util.Base64.encodeToString(jpeg.toByteArray(), android.util.Base64.NO_WRAP);
        Boolean[] kept = new Boolean[1];
        f.offer("https://kisskh.co/Drama/X/Episode-3?id=1&ep=3", data, k -> kept[0] = k);
        settle(() -> kept[0] != null);
        assertTrue("the page's picture of its video is kept", kept[0]);
        for (String nothing : new String[]{"", "data:,", "data:image/jpeg;base64,!!!", "not a picture"}) {
            kept[0] = null;
            f.offer("https://kisskh.co/x", nothing, k -> kept[0] = k);
            settle(() -> kept[0] != null);
            assertFalse("no picture from \"" + nothing + "\"", kept[0]);
        }
        assertNull(f.get("https://kisskh.co/x"));
    }

    @Test
    public void episodesAreNamedWithTheirNumberWhenOnlyTheAddressSaysIt() {
        assertEquals("FlixTor: every episode page is called after the show", "Wentworth: Halfway Home \u00b7 S1 E2",
                Hosts.name("Watch all Episodes of Wentworth: Halfway Home Online Free - FlixTor", "flixtor.to",
                        "https://flixtor.to/watch/tv/9876/wentworth-halfway-home/season/1/episode/2"));
        assertEquals("a film: just its name", "The Rainmaker",
                Hosts.name("Watch The Rainmaker Online Free - FlixTor", "flixtor.to", "https://flixtor.to/watch/movie/123/the-rainmaker"));
        assertEquals("the title already says the episode", "Perfect Crown Episode 2",
                Hosts.name("Perfect Crown Episode 2 | kisskh", "kisskh.co", "https://kisskh.co/Drama/Perfect-Crown/Episode-2?id=11923&ep=207852"));
        assertEquals("S01E02 in the title counts", "Show S01E02",
                Hosts.name("Show S01E02 - FlixTor", "flixtor.to", "https://flixtor.to/watch/tv/1/show/season/1/episode/2"));
        assertEquals("an address like ?season=2&episode=11", "Show \u00b7 S2 E11",
                Hosts.name("Show", "example.com", "https://example.com/tv?season=2&episode=11"));
        assertEquals("", Hosts.name("", "flixtor.to", "https://flixtor.to/watch/tv/1/x/season/1/episode/2"));
        // Episodes of one show are known as one (Back goes past them), a list of them or a film isn't an episode.
        String show = Hosts.show("https://kisskh.co/Drama/True-Beauty/Episode-1?id=975&ep=29922");
        assertNotNull(show);
        assertEquals(show, Hosts.show("https://kisskh.co/Drama/True-Beauty/Episode-12?id=975&ep=29940"));
        assertNotEquals(show, Hosts.show("https://kisskh.co/Drama/Perfect-Crown/Episode-1?id=1&ep=2"));
        assertNull(Hosts.show("https://kisskh.co/Drama/True-Beauty?id=975"));
        assertEquals(Hosts.show("https://flixtor.to/watch/tv/1/x/season/1/episode/2"), Hosts.show("https://flixtor.to/watch/tv/1/x/season/2/episode/1"));
        assertNull(Hosts.show("https://flixtor.to/watch/movie/123/the-rainmaker"));
        assertEquals(Hosts.show("https://www.miruro.tv/watch/9/a-show?ep=1"), Hosts.show("https://www.miruro.tv/watch/9/a-show?ep=2"));
        assertNull(Hosts.show("https://crackstreams.fi/stream/episode"));
        assertNull(Hosts.show(null));
    }

    // 2.33: names seen on the TV with the site's words still in them.
    @Test
    public void pageNamesLoseTheSitesWordsAtTheEndAndSearchBait() {
        assertEquals("PPV: the site named at the end, no mark before it", "Real Zaragoza vs. Barcelona",
                Hosts.title("Watch Real Zaragoza vs. Barcelona for free on ppv.st", "ppv.st"));
        assertEquals("and on a PPV mirror", "Manchester City vs. Bradford City",
                Hosts.title("Watch Manchester City vs. Bradford City for free on ppv.tj", "ppv.tj"));
        assertEquals("CrackStreams' search-engine bait", "NFL Network",
                Hosts.title("NFL Network - Reddit NFLStreams - CrackStreams", "crackstreams.fi"));
        assertEquals("\"on\" inside a name stays", "Murder on the Orient Express",
                Hosts.title("Watch Murder on the Orient Express Online Free - FlixTor", "flixtor.to"));
        assertEquals("another website named at the end stays", "Highlights on youtube.com",
                Hosts.title("Highlights on youtube.com", "ppv.st"));
    }

    @Test
    public void theUsualSitesHaveTheirOwnFitAndOthersNone() {
        SiteFit crack = SiteFit.of("crackstreams"), kiss = SiteFit.of("kisskh"),
                flix = SiteFit.of("flixtor"), ppv = SiteFit.of("ppv"), other = SiteFit.of("somewhere"), none = SiteFit.of(null);
        assertTrue("CrackStreams' live chat", crack.blocks("st.chatango.com"));
        assertTrue(crack.blocks("chatango.com"));
        assertFalse("not a look-alike", crack.blocks("notchatango.com"));
        assertFalse("only on its own site", kiss.blocks("chatango.com"));
        assertTrue("CrackStreams: its player fits the TV", crack.css().contains("#videoPlayer"));
        assertTrue("kisskh: bigger subtitles", kiss.css().contains("video::cue{font-size:130%"));
        assertTrue("kisskh: its icons aren't words", kiss.css().contains("font-family:'Material Icons'"));
        assertTrue("FlixTor: the button over its posters", flix.css().contains(".back-to-top"));
        assertTrue("FlixTor: its fireworks, whatever the season", flix.decoration("/assets/festive/newyear/newyear.js"));
        assertTrue(flix.decoration("/assets/festive/festive.css"));
        assertFalse("its own script stays", flix.decoration("/assets/js/main.min.js") || flix.decoration(null) || flix.blocks("flixtor.to"));
        assertFalse("on FlixTor only", kiss.decoration("/assets/festive/festive.css") || none.decoration("/assets/festive/festive.css"));
        assertTrue("PPV: its Christmas lights and snow go", ppv.css().contains(".christmas-decor{display:none!important}"));
        assertTrue("PPV: its chat goes", ppv.css().contains("#chat-slot-mobile{display:none!important}"));
        assertTrue("PPV: its search box at the top, not pinned over the games", ppv.css().contains("position:absolute!important;top:0"));
        SiteFit buff = SiteFit.of("buffstreams"), miruro = SiteFit.of("miruro");
        assertTrue("BuffStreams: its player as big as the screen", buff.css().contains("iframe#cx-iframe){height:calc(100vh"));
        assertTrue("Miruro: its notices go", miruro.css().contains("[class*=\"_banner_\"][role=status]{display:none!important}"));
        assertTrue("Miruro: the comments", miruro.blocks("theanimecommunity.com"));
        assertEquals("Delaware vs Rutgers", Hosts.name("Delaware vs Rutgers Live Streams - Buffstreams", "mybuffstreams.plus", null));
        assertEquals("Your lie in April \u00b7 Episode 2", Hosts.name("Watch Your lie in April \u00b7 Miruro", "www.miruro.tv",
                "https://www.miruro.tv/watch/VBeu/your-lie-in-april?ep=2&audio=sub"));
        assertFalse(miruro.live());
        for (SiteFit f : new SiteFit[]{crack, ppv, buff}) assertTrue(f.id + ": live games only", f.live());
        for (SiteFit f : new SiteFit[]{kiss, flix, other, none}) assertFalse(f.id + ": shows and films", f.live());
        for (SiteFit f : new SiteFit[]{other, none}) {
            assertEquals("any other website: the general way only", "", f.css());
            assertNull(f.script);
            assertFalse(f.blocks("chatango.com"));
        }
        // Each hidden part its own rule: one this TV's browser doesn't know can't cancel the others.
        for (String line : crack.css().split("\n")) assertTrue(line, line.endsWith("}"));
    }

    @Test
    public void pausedTheControlsStayUntilItPlaysWithWhatPlaysAndWhenItEnds() throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false);
        Context c = RuntimeEnvironment.getApplication();
        Ui.loadFonts(c.getAssets());
        Hud hud = new Hud(c);
        // On a screen, as in the app: a view on none never starts its fades (they wait for it to be shown).
        Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(hud);
        idle();
        hud.setTitle("The First Frost Episode 2", "kisskh.co");
        TextView title = get(hud, "title"), ends = get(hud, "ends");
        View symbol = get(hud, "symbol");
        JSONObject paused = new JSONObject().put("time", 1200).put("length", 2880).put("playing", false);
        hud.paused(paused);
        ShadowLooper.idleMainLooper(90, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("paused: still showing after a minute and a half", View.VISIBLE, hud.getVisibility());
        assertEquals(1f, hud.getAlpha(), 0.01f);
        assertEquals("The First Frost Episode 2", title.getText().toString());
        assertTrue("when it ends: " + ends.getText(), ends.getVisibility() == View.VISIBLE && ends.getText().toString().startsWith("Ends at "));
        assertEquals("the big pause sign goes after a moment", 0f, symbol.getAlpha(), 0.01f);
        assertEquals("the sign itself can be seen (it was drawn at 1 of 255)", 255, ((android.widget.ImageView) symbol).getImageAlpha());
        // A skip while paused: still paused, so it stays.
        hud.show(R.drawable.ic_forward_10, "+10 seconds", new JSONObject().put("time", 1210).put("length", 2880), 2200);
        ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("a skip while paused keeps it up", View.VISIBLE, hud.getVisibility());
        // Played some other way ("Hey Google, play"): it goes.
        hud.playing();
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(View.GONE, hud.getVisibility());
        // Playing: a moment, then gone. A live game: no "Ends at".
        hud.show(R.drawable.ic_play_arrow, "", new JSONObject().put("time", 5).put("length", 0).put("live", true).put("playing", true), 1500);
        assertEquals(View.GONE, ends.getVisibility());
        ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(View.GONE, hud.getVisibility());
        // 2.33: a live game whose player gives a length (the seconds it keeps: "0:03 / 0:20" on PPV): "Live", no bar.
        View bar = get(hud, "bar");
        TextView time = get(hud, "time");
        hud.show(0, "", new JSONObject().put("time", 3).put("length", 20).put("live", true).put("playing", true), 1500);
        assertEquals("Live", time.getText().toString());
        assertEquals(View.INVISIBLE, bar.getVisibility());
        assertEquals(View.GONE, ends.getVisibility());
        // A clip under 2 minutes: its bar, but no "Ends at".
        hud.show(0, "", new JSONObject().put("time", 3).put("length", 60).put("playing", true), 1500);
        assertEquals(View.VISIBLE, bar.getVisibility());
        assertEquals(View.GONE, ends.getVisibility());
    }
}

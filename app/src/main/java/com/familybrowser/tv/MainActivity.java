package com.familybrowser.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The only screen of the app. It shows the start screen or a website, with panels
 * ("overlays") on top, and handles every remote-control button in dispatchKeyEvent().
 *
 * Who gets a button press:
 *   1. the TV keyboard, while it is open (Back closes it)
 *   2. the top overlay, if any is open
 *   3. a video that fills the screen (OK = play/pause, left/right = skip)
 *   4. the website (arrows = pointer, OK = click)
 *   5. the start screen
 */
public final class MainActivity extends Activity {
    private SiteStore store;
    private Vault vault;
    private Icons icons;
    private AdBlocker adBlocker;
    private HomeScreen home;
    private Browser browser;
    private Pointer pointer;
    private PointerView pointerView;
    private Overlays overlays;
    private Hud hud;
    private Loading loading;
    private Toaster toaster;
    private MediaControls media;            // Google Assistant and the TV's "now playing" panel
    private Watched watched;                // "Continue watching" on My Websites
    private Frames frames;                  // and a moment of each of its videos, to show there
    private boolean stillUp;                // carrying on: the show's picture covers the page until its video plays
    private final Runnable stillAway = this::dropStill;
    private String frameOf;                 // the page whose video was last pictured, and when (uptime)
    private long frameAt, videoModeAt;      // (videoModeAt: when a video last started filling the TV)
    private Ring ring;                      // the yellow outline around what an arrow jumped to
    private TextView nextChip;              // "Next episode", near the end of an episode
    private boolean nextShown;
    private String nextDismissed = "";      // the episode whose Next episode button Back put away
    private int pressedArrow = -1;          // an arrow that is down on a page (it jumped already; held on, it moves)
    private boolean arrowMoving;            // that arrow is held: the pointer moves freely
    private boolean arrowsMore;             // another arrow came in while it moved: surely a hold
    private boolean menuWaits;              // Up at the very top of a page: the menu, once Up is let go (held: the pointer)
    private float movedFromX, movedFromY;   // where the pointer was when it started moving freely
    private int presses;                    // arrow presses on pages (what an older one still had to do is let go)
    private boolean okWaits, okReleased;    // OK came while a jump was still gliding: it clicks when that has landed
    private int landings;                   // counts jumps landed (an answer for an older one is let go)
    // An arrow jumps as it goes down. Held this long, the pointer moves on freely from there (Android's own menus repeat
    // a key from 400 ms). Let go before STILL_A_JUMP_MS, by the remote's own clock, it was only a slow press: the pointer
    // goes back to what it jumped to. (Seen 2026-12-14: Up and Down sometimes "slip" past the player. At 300 ms a slow
    // press, or a release that came late over the remote's radio, moved the pointer a little.)
    private static final long HOLD_TO_MOVE_MS = 400, STILL_A_JUMP_MS = 700;
    private long leftAt;                    // when the app went behind another (0: in front)
    private boolean lastLive, lastPlaying, liveWasPlaying;
    private int notedBlockedPage = -1;
    private String resumedPage = "";     // page number and address: a page that changes address by script is a new one
    private Site openedTile;                // a tile just opened: did its site send us to a new address?
    private long openedTileAt, listReadAt, nextAt;
    private long fullEndedAt, viewerLeftFullAt;   // when full screen last ended; when the viewer last left it
    private String stuckUrl = "";                  // a frozen page video: on which page, how many tries so far
    private int stuckTries;
    private double stuckTime = -1;
    private boolean saidWaiting;                   // that this page's video hasn't begun
    private long stuckSince;
    private boolean playedHere;                    // the page's video has moved on this page (so it isn't just slow to start)
    private Updater.Release waitingRelease;       // an update waiting for "install apps" to be allowed
    private String reopenWhenBack;                 // a page closed for memory while KTV was behind another app
    private String closedWhileAway;                // the same on a small box: only said, not opened again
    private boolean updating;
    private final Set<String> triedAddresses = new HashSet<>();   // the addresses of openedTile tried so far
    private final Runnable refreshMediaSoon = this::refreshMedia;
    private boolean videoLive = true;       // the video on screen has no end (no speed choice then)
    private int speed = 100;                // playback speed of the page's video, in percent
    private FrameLayout root;
    private ActionMode actionMode;          // text-selection toolbar, if open
    private boolean browsing;               // false = start screen

    private final Handler handler = new Handler(Looper.getMainLooper());

    // Start screen: tap OK opens, hold OK shows the menu. (On websites OK is the finger.)
    private final HoldKey homeOk = new HoldKey(this::homeTapped, this::homeHeld);
    // Video filling the screen: tap OK = play/pause, hold OK = menu.
    private final HoldKey videoOk = new HoldKey(this::videoToggle, this::showBar);
    private final HoldKey back = new HoldKey(this::backTapped, this::backHeld);

    private Sheet leaveSheet;               // the last "Leave this website?" question
    private boolean zapping;                // the next OK removes what it points at
    private int clicksAgain;                // how often a click was repeated for the viewer
    private boolean toldAboutTvPlayer;
    private boolean overlayOkArmed;         // the current OK press began inside the overlay
    private boolean browseOkDown;           // the current OK press began on the page
    private boolean videoReachable;         // the full-screen video answers to our buttons
    private int reachTries;                 // which reachVideo look is the latest
    private long lastClick, lastBack, lastKeyDown, lastReopened;
    // No button pressed (nor a voice command) for this long while a video plays: it pauses and asks "Still watching?"
    // (a viewer asleep in front of a series that plays on by itself). Paused, the TV's screen saver and sleep can come.
    static final long STILL_WATCHING_MS = 3 * 3600_000L;
    private long lastActive = SystemClock.uptimeMillis();     // (uptime: the TV's own sleep doesn't count)
    private Sounds sounds;                  // moving about on My Websites
    private Skips skips;                    // Left/Right on a video: quick presses add up to one jump
    private JSONObject seenVideo;           // the page video's last state, and when (for where a gathered jump lands)
    private long seenVideoAt;
    private int backsInARow;
    private final Set<String> noticed = new HashSet<>();
    private final Set<String> noAutoFull = new HashSet<>();   // sites where Back undid "auto full screen"
    private boolean autoFullDone;
    private int startTries;                 // how often this page's waiting video was started, and when last
    private long startedAt;
    private boolean ranHere;                // this page's video has played: paused now, it's the viewer's doing
    private long silentSince;               // a player in a frame that hasn't answered since then (0: none)
    private long deadAt;                    // when this page's player turned out not to be there
    private int soundPage;
    private boolean showPointerSoon;        // a site was just opened and is still loading

    // ------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Reset.atStart(this);                // (before anything is read, or the web engine starts)
        // Only the test copy (never the signed release) lets a computer inspect its pages.
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
            // The test copy also writes to the log (tag StrictMode) whenever the main thread waits on the disk or
            // the network: that's what makes the remote feel slow.
            android.os.StrictMode.setThreadPolicy(new android.os.StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads().detectDiskWrites().detectNetwork().detectCustomSlowCalls().penaltyLog().build());
        }
        Ui.loadFonts(getAssets());
        Device.look(this);
        store = new SiteStore(this);
        new java.io.File(getCacheDir(), "ktv-update.apk").delete();     // an update downloaded before: used or not, done
        vault = new Vault(this);
        watched = new Watched(this);
        frames = new Frames(this);
        adBlocker = new AdBlocker();
        adBlocker.load(getAssets());
        icons = new Icons(this, host -> home.onIcon(host));

        // Layers, bottom to top.
        root = new FrameLayout(this);
        root.setClipChildren(false);               // (the Next episode button's hard shadow)
        home = new HomeScreen(this, icons, this::homeTapped);
        home.setFrames(frames);
        sounds = new Sounds(this);
        FrameLayout page = new FrameLayout(this), full = new FrameLayout(this), layer = new FrameLayout(this);
        page.setVisibility(View.GONE);
        full.setVisibility(View.GONE);
        full.setBackgroundColor(0xFF000000);
        pointerView = new PointerView(this);
        pointerView.setVisibility(View.GONE);
        hud = new Hud(this);
        hud.whenShown(on -> browser.liftSubtitles(on));
        loading = new Loading(this);
        toaster = new Toaster(this);
        for (View v : new View[]{home.view, page, full, loading, hud}) root.addView(v, matchParent());
        ring = new Ring(this);
        root.addView(ring, new FrameLayout.LayoutParams(0, 0));
        nextChip = Ui.text(this, "", 20, R.color.on_focus, Ui.BOLD);
        nextChip.setBackground(new Ui.Plate(getColor(R.color.focus), 0, 0, Ui.px(this, Ui.CORNER), 0, 0));
        nextChip.setPadding(Ui.px(this, 26), Ui.px(this, 12), Ui.px(this, 26), Ui.px(this, 12));
        nextChip.setVisibility(View.GONE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.END);
        np.setMargins(0, 0, Ui.px(this, 52), Ui.px(this, 100));      // inside the safe area, above the video's hints
        root.addView(nextChip, np);
        root.addView(pointerView, new FrameLayout.LayoutParams(Ui.px(this, 80), Ui.px(this, 80)));
        root.addView(layer, matchParent());
        root.addView(toaster, matchParent());
        setContentView(root);
        root.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, or, ob) -> {
            tallest = Math.max(tallest, b - t);
            boolean now = b - t < tallest * 0.8f;
            if (now != typing) handler.post(() -> keyboardChanged(now));
        });

        overlays = new Overlays(layer, this::overlaysChanged, home.view, page, full);
        browser = new Browser(this, page, full, adBlocker, store, new Scripts(getAssets()), new PageEvents());
        skips = new Skips(seconds -> videoCommand("seek", seconds, seconds < 0 ? R.drawable.ic_replay_10 : R.drawable.ic_forward_10,
                Skips.label(seconds)), (seconds, label) -> {
            if (browser.isVideoMode()) hud.show(seconds < 0 ? R.drawable.ic_replay_10 : R.drawable.ic_forward_10, label, landing(seconds), 2200);
        });
        pointer = new Pointer(root, pointerView, browser, new PointerEvents());
        media = new MediaControls(this, new MediaCommands());
        applyPointerSettings();
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) listenForTests();
        store.settle();                     // the usual sites (the app's own list until GitHub's is read)
        showWatched();
        frames.load(watchedPages(), home::onFrames);
        home.setSections(new HomeScreen.Sections() {
            @Override
            public String of(Site site) {
                return store.section(site);
            }

            @Override
            public List<String> order() {
                return store.usual.sections();
            }
        });
        home.show(store.sites, 0);
        home.selectFirst();
        for (Site s : store.sites) icons.fetch(s.url, s.host());
        home.whenChosen(() -> {
            handler.removeCallbacks(headStart);
            handler.postDelayed(headStart, 250);
        });

        // Start the web engine quietly, so the first site opens faster.
        handler.postDelayed(this::prepareBrowser, 1500);
        root.postDelayed(this::watchVideo, 10000);
    }

    private void prepareBrowser() {
        if (browsing || isFinishing()) return;
        if (SystemClock.uptimeMillis() - lastKeyDown < 800) {           // not while someone presses buttons: it takes a moment
            handler.postDelayed(this::prepareBrowser, 500);
            return;
        }
        browser.prepare();
        headStart.run();
    }

    /** On My Websites, resting on a site: the TV connects to it already, so OK opens it sooner. */
    private final Runnable headStart = () -> {
        if (browsing || leftAt != 0) return;
        String url = home.chosenUrl();
        if (url != null) browser.headStart(url);
    };

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    @Override
    protected void onStart() {
        super.onStart();
        home.refresh();
        if (closedWhileAway != null) {                 // a small box closed it for memory while away (onPageCrashed)
            toaster.show(closedWhileAway + " was closed while you were away, to free up memory.", 4500);
            closedWhileAway = null;
        }
        if (reopenWhenBack != null) {                  // closed for memory while away (onPageCrashed)
            String url = reopenWhenBack, host = Hosts.plain(String.valueOf(Uri.parse(url).getHost()));
            reopenWhenBack = null;
            open(url, host);
            toaster.show(host + " was closed to free up memory. Opening it again\u2026", 4500);
        }
        if (!browsing) refreshList();
        browser.onStart();
        if (ring.isOn()) follow(LANDED_LOOKS, SystemClock.uptimeMillis());
        lastActive = SystemClock.uptimeMillis();     // someone came back to KTV
        // Back after a while with a live game playing: on to what's happening now, not where it stopped.
        long away = leftAt == 0 ? 0 : SystemClock.elapsedRealtime() - leftAt;   // counts the TV's sleep too
        leftAt = 0;
        if (browsing && liveWasPlaying && away > 30000) {
            handler.postDelayed(() -> browser.video("live", 0, s -> {
                if (!s.optBoolean("found")) return;
                if (browser.isVideoMode()) hud.show(0, "Back to live", s, 2500);
                else toaster.note("Back to live");
            }), 1500);
        }
    }

    /** (Not onStart: on many TVs the setting is a panel at the side, with KTV still showing beside it.) */
    @Override
    protected void onResume() {
        super.onResume();
        if (waitingRelease != null && Updater.mayInstall(this)) {     // back from allowing KTV to install
            Updater.Release r = waitingRelease;
            waitingRelease = null;
            downloadAndInstall(r);
        }
    }

    @Override
    protected void onStop() {
        resetButtons();
        leftAt = SystemClock.elapsedRealtime();
        liveWasPlaying = lastLive && lastPlaying;
        if (browsing) browser.video("state", 0, this::saveProgress);  // how far the video got (the TV may go off next)
        media.clear();                      // the page's video stops behind other apps
        handler.removeCallbacks(ringFollow);
        browser.onStop();
        super.onStop();
    }

    private BroadcastReceiver testReceiver;

    /**
     * Test copy only: a computer can put the pointer at an exact spot with
     * adb shell am broadcast -a com.familybrowser.tv.TEST_POINTER --ef x 0.5 --ef y 0.5
     * (Before Android 13 there is no "exported" flag to give.)
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void listenForTests() {
        testReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                pointer.showAt(intent.getFloatExtra("x", 0.5f), intent.getFloatExtra("y", 0.5f));
            }
        };
        IntentFilter filter = new IntentFilter("com.familybrowser.tv.TEST_POINTER");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(testReceiver, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(testReceiver, filter);
    }

    @Override
    protected void onDestroy() {
        if (testReceiver != null) unregisterReceiver(testReceiver);
        handler.removeCallbacksAndMessages(null);
        overlays.closeAll();
        pointer.stop();
        media.release();
        sounds.release();
        browser.destroy();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) browser.trimMemory();
        if (level >= TRIM_MEMORY_UI_HIDDEN || level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL) icons.trim();
    }

    /** Another window (a drop-down list, a system panel) takes over: forget all held buttons. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) resetButtons();
    }

    private void resetButtons() {
        homeOk.reset();
        videoOk.reset();
        back.reset();
        overlayOkArmed = false;
        browseOkDown = false;
        handler.removeCallbacks(slowOk);
        okWaits = false;
        menuWaits = false;
        handler.removeCallbacks(startMoving);
        pressedArrow = -1;
        arrowMoving = false;
        ring.press(false);
        if (!browsing) home.press(false);
        pointer.releaseAll();
    }

    private void overlaysChanged() {
        resetButtons();                     // a button still held must not act on the new screen
        handler.removeCallbacks(refreshMediaSoon);
        handler.postDelayed(refreshMediaSoon, 1500);   // the TV player may have opened or closed
        if (overlays.any()) {
            pointer.stop();
            hud.hide();
            hideRing(false);
        } else if (browsing) {
            if (autoWhenClosed) {
                autoWhenClosed = false;
                handler.removeCallbacks(autoCheck);
                handler.postDelayed(autoCheck, 600);
            }
            browser.focus();
            if (!remoteMode()) backOnPage();
        } else {
            home.refresh();
        }
    }

    private int tallest;                    // the screen's height, without the TV's keyboard
    private boolean typing;                 // the TV's keyboard is up: the page is squeezed above it, and has the keys

    /** No outline on a page while the TV's keyboard is up (it sat beside the box being typed in); back round it after. */
    private void keyboardChanged(boolean up) {
        if (typing == up) return;
        typing = up;
        if (!browsing) return;
        if (up) {
            hideRing(false);
            return;
        }
        handler.postDelayed(() -> {
            if (typing || !onPage() || remoteMode()) return;
            browser.jumped(j -> {
                if (!typing && onPage() && !ring.isOn() && j.has("l")) landOn(j);
            });
        }, 250);
    }

    /** A menu closed over a page: the outline comes back round what it was on, or else the pointer shows where it is. */
    private void backOnPage() {
        browser.jumped(j -> {
            if (!onPage()) return;
            if (j.has("l") && inside(j, pointer.x(), pointer.y())) landOn(j);
            else pointer.moveTo(pointer.x(), pointer.y());
        });
    }

    // ------------------------------------------------------------ remote control

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    /** Arrow number used by Pointer, or -1 if this isn't an arrow. */
    private static int arrow(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  return Pointer.LEFT;
            case KeyEvent.KEYCODE_DPAD_UP:    return Pointer.UP;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Pointer.RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN:  return Pointer.DOWN;
            default: return -1;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Keys typed by the on-screen keyboard belong to the text box.
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0) return super.dispatchKeyEvent(event);

        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            lastKeyDown = lastActive = SystemClock.uptimeMillis();
            if (stillUp) dropStill();                    // the viewer does something: the page, not the picture
            else if (browsing && paintedAt != 0 && loading.covering()) uncoverNow();
        }
        // "Opening…" with nothing of the page there yet: the arrows and OK have nothing to act on (Back and the menu do).
        if (browsing && paintedAt == 0 && loading.covering() && !overlays.any() && (isOk(code) || arrow(code) >= 0)) return true;
        if (code == KeyEvent.KEYCODE_BACK) {
            back.handle(event);
            return true;
        }
        if (overlays.any()) return overlayKey(event, code);
        boolean first = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        if (browsing && extraKey(event, code, first)) return true;

        if (isOk(code)) {
            if (!browsing) homeOk(event);
            else if (remoteMode()) videoOk.handle(event);
            else browseOk(event);
            return true;
        }
        int arrow = arrow(code);
        if (arrow >= 0) {
            if (!browsing) homeArrow(event, arrow);
            else if (remoteMode()) videoArrow(event, arrow);
            else browseArrow(event, arrow);
            return true;
        }
        if (first && code == KeyEvent.KEYCODE_MENU && !browsing) {
            homeHeld();
            return true;
        }
        return super.dispatchKeyEvent(event);   // volume, letters, ...
    }

    /** Overlays use Android's normal focus handling, with two safety rules. */
    private boolean overlayKey(KeyEvent event, int code) {
        if (overlays.top().onKey(event)) return true;
        if (isOk(code)) {
            // An OK press that began before this overlay opened must not press anything in it.
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) overlayOkArmed = true;
            if (!overlayOkArmed) return true;
            if (event.getAction() == KeyEvent.ACTION_UP) overlayOkArmed = false;
            return super.dispatchKeyEvent(event);
        }
        int arrow = arrow(code);
        if (arrow >= 0 && event.getAction() == KeyEvent.ACTION_DOWN) {
            // Safety net: if nothing in the panel has the focus (the focused item went away),
            // the arrows would do nothing at all. Give the focus back to the panel instead.
            if (overlays.top().root.findFocus() == null) {
                overlays.top().takeFocus();
                return true;
            }
            if (overlays.top().onArrow(arrow)) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Keys that only some remotes have. */
    private boolean extraKey(KeyEvent event, int code, boolean first) {
        switch (code) {
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_GUIDE:
                if (first) showBar();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (first) {
                    if (browser.isVideoMode()) videoToggle();
                    else pagePlayPause();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (first) {
                    if (browser.isVideoMode()) videoCommand("play", 0, R.drawable.ic_play_arrow, "");
                    else playFull();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                if (first) videoCommand("pause", 0, R.drawable.ic_pause, "");
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (event.getAction() == KeyEvent.ACTION_DOWN) videoSeek(-1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (event.getAction() == KeyEvent.ACTION_DOWN) videoSeek(1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (first && !browser.isVideoMode()) pointer.scrollPage(-1);
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (first && !browser.isVideoMode()) pointer.scrollPage(1);
                return true;
            default:
                return false;
        }
    }

    /** OK on My Websites: the tile gives a little as it goes down, so the press is seen before anything opens. */
    private void homeOk(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_UP) {
            home.press(false);
        } else if (event.getRepeatCount() == 0) {
            home.press(true);
            handler.removeCallbacks(headStart);
            headStart.run();
        }
        homeOk.handle(event);
    }

    private void homeArrow(KeyEvent event, int arrow) {
        // Repeats count too, so holding an arrow keeps moving. Not while OK is down.
        if (event.getAction() != KeyEvent.ACTION_DOWN || homeOk.isDown()) return;
        int area = home.area(), at = home.selected();
        switch (arrow) {
            case Pointer.LEFT:  home.move(-1, 0); break;
            case Pointer.RIGHT: home.move(1, 0);  break;
            case Pointer.UP:    home.move(0, -1); break;
            default:            home.move(0, 1);
        }
        boolean moved = area != home.area() || at != home.selected();       // (not at the end of a row: nothing to hear)
        if (moved) sounds.move(moveSound());
    }

    /** How loud moving about on My Websites is (Sounds.LEVELS). */
    private int moveSound() {
        return store.number("moveSoundLevel", store.on("moveSound", true) ? Sounds.MEDIUM : 0);     // (2.41 and 2.42 kept only on or off)
    }

    private void browseOk(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) return;
            if (zapping) {
                zap();
                return;
            }
            browseOkDown = true;
            okReleased = false;
            okWaits = browser.settling();
            handler.removeCallbacks(slowOk);
            handler.postDelayed(slowOk, SLOW_OK_MS);
            if (!okWaits) {
                pressPage();
                return;
            }
            // An arrow's jump is still on its way (the page glides): it ends now, so the click lands on what it jumped to.
            browser.land(() -> {
                if (!okWaits) return;                    // (a menu opened meanwhile)
                okWaits = false;
                pressPage();
                if (okReleased) handler.postDelayed(this::releasePage, 50);
            });
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            handler.removeCallbacks(slowOk);
            boolean ours = browseOkDown;
            browseOkDown = false;
            if (okWaits) {
                if (event.isCanceled()) okWaits = false;
                else okReleased = true;
            } else if (event.isCanceled()) {
                pointer.touchCancel();
                ring.press(false);
            } else if (ours) {
                releasePage();
            } else {
                pointer.touchUp();
            }
        }
    }

    private static final int SLOW_OK_MS = 330;

    /**
     * OK pressed slowly is still a click: it counts now, without waiting for the button to come up. (Half a second is a
     * long press for the web page: that selected words or picked the link up, and nothing opened.)
     */
    private final Runnable slowOk = () -> {
        if (!browseOkDown || !browsing) return;
        browseOkDown = false;
        if (okWaits) okReleased = true;                  // (its jump is still landing: then)
        else releasePage();
    };

    /** OK goes down on the page. */
    private void pressPage() {
        clicksAgain = 0;
        wentBack = false;
        lastClick = SystemClock.uptimeMillis();
        clickedOnPage = thisPage();
        float[] near = browser.nearMiss(pointer.x(), pointer.y());
        if (near != null) pointer.moveTo(near[0], near[1]);   // just missed a link or button: land on it
        else if (!ring.isOn()) pointer.moveTo(pointer.x(), pointer.y());     // (the outline has gone: show where OK goes)
        browser.beforeClick(pointer.x(), pointer.y());
        noteTypedSignIn();                  // this click may be the "Sign in" button
        noteSignOutClick();                 // or "Sign out": then don't sign straight back in
        noteSignInClick();                  // (until they ask to sign in again)
        ring.press(true);
        pointer.touchDown();
    }

    private void releasePage() {
        pointer.touchUp();
        ring.press(false);
        // A link to another page: the outline breathes until that page comes, so it's plain that OK was taken.
        if (browser.clickedLink()) ring.await();
        afterClick();
    }

    private void browseArrow(KeyEvent event, int arrow) {
        // Settings: arrows only move the pointer. Over a full-screen video (its site's own buttons) too.
        if (!store.on("arrowsJump", true) || browser.isFullscreen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) pointer.arrowDown(arrow);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                pointer.arrowUp(arrow);
            }
            return;
        }
        // A press jumps to the nearest link, button or poster that way, as it goes down; held, the pointer moves on freely.
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) return;            // (the hold is noticed by the timer)
            if (arrowMoving) {                                  // another arrow while moving: moves too
                arrowsMore = true;
                pointer.arrowDown(arrow);
                return;
            }
            pressedArrow = arrow;
            menuWaits = false;
            handler.removeCallbacks(startMoving);
            handler.postDelayed(startMoving, HOLD_TO_MOVE_MS);
            jump(arrow, false, false, pointer.x(), pointer.y());
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (arrowMoving) {
                pointer.arrowUp(arrow);
                if (arrow == pressedArrow) {
                    arrowMoving = false;
                    pressedArrow = -1;
                    if (event.getEventTime() - event.getDownTime() < STILL_A_JUMP_MS && !event.isCanceled() && !arrowsMore) {
                        backOnJumped();                                 // a slow press, not a hold
                    } else {
                        browser.jump(0, 0, "forget", false, false, null);      // the pointer moved: jumps start from it
                    }
                }
                return;
            }
            if (arrow != pressedArrow) return;
            handler.removeCallbacks(startMoving);
            pressedArrow = -1;
            if (menuWaits) {
                menuWaits = false;
                showBar();
            }
        }
    }

    /** The arrow is still down after a moment: it's a hold, so the pointer moves on freely. (What it jumped to is
     *  forgotten only when the hold ends: let go soon after, it was a slow press after all.) */
    private final Runnable startMoving = () -> {
        if (pressedArrow < 0 || !browsing) return;
        arrowMoving = true;
        arrowsMore = false;
        menuWaits = false;
        movedFromX = pointer.x();
        movedFromY = pointer.y();
        fresh = false;
        hideRing(false);
        pointer.arrowDown(pressedArrow);
    };

    /** The pointer slid a little during a slow press: back, onto what the press jumped to. */
    private void backOnJumped() {
        pointer.moveTo(movedFromX, movedFromY);
        browser.jumped(j -> {
            if (j.has("l") && onPage()) landOn(j);
        });
    }

    /** The viewer is on the page itself: nothing over it, no video filling the TV, no arrow held. */
    private boolean onPage() {
        return browsing && !overlays.any() && !browser.isVideoMode() && !arrowMoving;
    }

    private static final String[] DIRECTIONS = {"left", "up", "right", "down"};     // by Pointer.LEFT...

    /**
     * To the nearest thing to click that way (glide.js: with nothing more in view, the page goes on by itself first).
     * again: a second look for the same press; on: the pointer was on something (outlined) then; fromX, fromY: from there.
     */
    private void jump(int arrow, boolean again, boolean on, float fromX, float fromY) {
        int mine = again ? presses : ++presses;
        boolean first = fresh && !again && !ring.isOn();
        fresh = false;
        browser.jump(fromX, fromY, DIRECTIONS[arrow], again, first, r -> {
            if (!onPage()) return;
            if (r.has("l")) {
                landOn(r);
                return;
            }
            if (r.optBoolean("paged")) {
                // The page went on, but nothing to land on is there yet (a list that loads as you go): once more, a
                // moment after it came to rest.
                boolean wasOn = ring.isOn();
                hideRing(false);
                handler.postDelayed(() -> {
                    if (mine == presses) lookAgainFrom(arrow, wasOn);
                }, Math.max(r.optInt("glide"), Browser.GLIDE_MS) + 120);
                return;
            }
            if (again && on) {
                // Nothing more that way, but the page moved: stay on what it was on (a player at the end of the
                // page: the pointer used to stay put on the screen, under the play button, with no outline).
                browser.jumped(j -> {
                    if (!onPage()) return;
                    if (j.has("l")) landOn(j);
                    else stayOrPlayer(arrow);
                });
                return;
            }
            if (again || !r.optBoolean("end")) {
                stayOrPlayer(arrow);                            // at least show where the pointer is
                return;
            }
            browser.probe(pointer.x(), pointer.y(), false, p -> {
                if (!onPage() || mine != presses) return;
                if (arrow == Pointer.UP ? p.optBoolean("canUp") : p.optBoolean("canDown")) {
                    // Something only the wheel can move (inside a player's or a component's own page).
                    boolean wasOn = ring.isOn();
                    hideRing(false);
                    pointer.scrollPage(arrow == Pointer.UP ? -1 : 1);
                    handler.postDelayed(() -> {
                        if (mine == presses) lookAgainFrom(arrow, wasOn);
                    }, 380);
                } else if (arrow != Pointer.UP) {
                    stayOrPlayer(arrow);
                } else if (pressedArrow == Pointer.UP) {
                    menuWaits = true;                           // at the very top: the menu, once Up is let go
                } else {
                    showBar();
                }
            });
        });
    }

    /**
     * The page scrolled most of a screen because nothing more was in view that way: look again from where the thing
     * it was on is now (it moved with the page), or, if that went off the screen, from the edge it went past. From
     * the pointer's old spot instead, the rows that just came into view above it were passed over (kisskh: Down from
     * "Lastest Update" went to "Top C-Drama", skipping "Top K-Drama").
     */
    private void lookAgainFrom(int arrow, boolean wasOn) {
        if (!onPage()) return;
        browser.jumped(j -> {
            if (!onPage()) return;
            float w = root.getWidth(), h = root.getHeight(), x = pointer.x(), y = pointer.y();
            String off = j.optString("off");
            if (wasOn && j.has("l")) {
                float top = Math.max(0, (float) j.optDouble("t")), bottom = Math.min(1, (float) (j.optDouble("t") + j.optDouble("h")));
                float left = Math.max(0, (float) j.optDouble("l")), right = Math.min(1, (float) (j.optDouble("l") + j.optDouble("w")));
                x = (left + right) / 2 * w;
                y = (top + bottom) / 2 * h;
            } else if (wasOn && off.equals(arrow == Pointer.UP ? "down" : "up")) {
                y = arrow == Pointer.UP ? h - 2 : 1;                 // it went past that edge, and all before it too
            }
            jump(arrow, true, wasOn, x, y);
        });
    }

    /**
     * Nothing more that way. On a player (the pointer inside one without its outline, as after coming back to its
     * page, or a press that only scrolled): onto its middle, where "play" is, outlined; otherwise it stays, and the
     * outline nudges that way: the press was seen, there's just nothing there.
     */
    private void stayOrPlayer(int arrow) {
        browser.jumped(j -> {
            if (!onPage()) return;
            if (j.has("l") && inside(j, pointer.x(), pointer.y())) {
                if (!ring.isOn()) {                             // (the outline had gone at the end of a row)
                    landOn(j);
                    return;
                }
                ring.bump(arrow == Pointer.LEFT ? -1 : arrow == Pointer.RIGHT ? 1 : 0,
                        arrow == Pointer.UP ? -1 : arrow == Pointer.DOWN ? 1 : 0);
                keepRing();
                pointer.stay();
                return;
            }
            browser.playerAt(pointer.x(), pointer.y(), p -> {
                if (!onPage()) return;
                if (p.has("l")) landOn(p);
                else pointer.moveTo(pointer.x(), pointer.y());
            });
        });
    }

    /** Is the point (pixels) inside the box {l, t, w, h} (0..1 of the screen)? */
    private boolean inside(JSONObject box, float x, float y) {
        float w = root.getWidth(), h = root.getHeight();
        float l = (float) box.optDouble("l") * w, t = (float) box.optDouble("t") * h;
        return x >= l - 4 && x <= l + (float) box.optDouble("w") * w + 4 && y >= t - 4 && y <= t + (float) box.optDouble("h") * h + 4;
    }

    /**
     * A moment after a click: the outline was on something the click took away (a menu's choice, a box's "Dismiss":
     * it stayed on an empty spot), or moved (PPV's "Change Stream" opens its list and the page scrolls). Taken away:
     * onto the player under the pointer, if any, else away. Moved: along with it, or away when it left the screen.
     */
    private final Runnable ringFollow = this::followRing;

    private void followRing() {
        if (!ring.isOn()) {
            clickLooks = 0;
            return;
        }
        followNext();
        if (!onPage()) return;                                  // (a panel is open over the page: after that)
        int mine = landings;
        boolean clicked = clickLooks > 0;
        if (clicked) clickLooks--;
        browser.jumped(j -> {
            if (mine != landings || !ring.isOn() || !onPage()) return;
            boolean there = j.has("l");
            if (there) {
                android.graphics.RectF box = ring.box();
                float dx = Math.abs((float) j.optDouble("l") * root.getWidth() - box.left);
                float dy = Math.abs((float) j.optDouble("t") * root.getHeight() - box.top);
                if (dx > 5 || dy > 5) {                                            // it moved: along with it
                    if (!clicked && settled()) livelyPage = browser.pageNumber();
                    landOn(j);
                }
            } else if (backAgain()) {
                return;
            } else if (j.has("off")) {
                hideRing(false);
                newStart(300);                  // the page moved on to another part of it: begin there
            }
            if (clicked) lookInLayer(mine, there);
            else if (!there && !j.has("off")) ringGone(mine);
        });
    }

    // When to look after what is outlined (ms after it was landed on, or clicked), then every FOLLOW_MS: a page can change
    // at any time. One look at a time, for as long as the outline shows.
    private static final int[] LANDED_LOOKS = {90, 1000, 2500}, CLICKED_LOOKS = {700, 1800};     // (menus close with a little animation)
    private static final int FOLLOW_MS = 4000, LIVELY_MS = 900;
    private int livelyPage = -1;            // a page that moves or changes what is outlined by itself (a rotating banner): looked at more often
    private int[] followLooks = LANDED_LOOKS;
    private int followed;                   // how many of those are done
    private long followFrom;

    private void follow(int[] looks, long from) {
        followLooks = looks;
        followed = 0;
        followFrom = from;
        followNext();
    }

    private void followNext() {
        handler.removeCallbacks(ringFollow);
        long now = SystemClock.uptimeMillis();
        long next = followed < followLooks.length ? followFrom + followLooks[followed++]
                : now + (livelyPage == browser.pageNumber() ? LIVELY_MS : FOLLOW_MS);
        handler.postAtTime(ringFollow, Math.max(next, now + 50));
    }

    private int clickLooks;                 // looks left at what the last click did on this page
    private boolean layerOpen;              // a menu or a list is open over the page: Back closes it first

    /** A click that opened something over the page (a menu, a list of sources): on into it; closed it: back to what opened it. */
    private void lookInLayer(int mine, boolean there) {
        browser.layer(r -> {
            if ((mine != landings && !there) || arrowMoving || !onPage() || clickLooks > 1) return;
            layerOpen = r.optBoolean("layer");
            if (r.has("l")) landOn(r);
            else if (!layerOpen && !there) ringGone(mine);
        });
    }

    /**
     * What was outlined isn't there any more: onto the player under the pointer, or whatever else took its place there
     * ("Load more" makes way for more): OK would click that. Nothing there: away.
     */
    private void ringGone(int mine) {
        browser.playerAt(pointer.x(), pointer.y(), p -> {
            if (mine != landings || !ring.isOn() || !onPage()) return;
            if (p.has("l")) {
                landOn(p);
                return;
            }
            if (settled()) livelyPage = browser.pageNumber();
            else if (presses == startPresses && lastClick < startFrom) {
                hideRing(false);
                newStart(300);                                  // the page is still filling in
                return;
            }
            browser.here(pointer.x(), pointer.y(), r -> {
                if (mine != landings || !ring.isOn() || !onPage()) return;
                if (r.has("l")) landOn(r);
                else hideRing(false);                           // (the next arrow goes on from here)
            });
        });
    }

    /** The page has been here a while: what changes now isn't the page still filling in. */
    private boolean settled() {
        return SystemClock.uptimeMillis() - startFrom > 6000;
    }

    // ---- where to begin on a page

    private boolean fresh;                  // the viewer hasn't moved on this page yet (or what was outlined has gone)
    private boolean ringOnPlayer;
    private int startLooks, startPresses;
    private static final int[] START_LOOKS = {500, 700, 1100, 1800, 2500};

    /**
     * A page the viewer hasn't moved on: its first real thing gets the outline by itself once it shows (as the TV's
     * own screens do), so OK opens it and it's plain where the arrows start. Pages that fill in later are looked at
     * again a few times. Any key ends it: then the first arrow goes there.
     */
    private void newStart(int ms) {
        fresh = true;
        startFrom = SystemClock.uptimeMillis();
        startPresses = presses;
        startLooks = 0;
        handler.removeCallbacks(startLook);
        handler.postDelayed(startLook, ms);
    }

    private final Runnable startLook = this::lookForStart;

    private void lookForStart() {
        if (!fresh || !browsing) return;
        if (loading.covering() || stillUp || wentBack || !onPage()) {
            if (startLooks < START_LOOKS.length) handler.postDelayed(startLook, START_LOOKS[startLooks++]);
            return;
        }
        if (ring.isOn()) return;
        int mine = presses, page = browser.pageNumber();
        browser.start(r -> {
            if (!fresh || mine != presses || page != browser.pageNumber() || !onPage() || ring.isOn() || lastClick > startFrom) return;
            if (r.has("l")) {
                fresh = false;
                landOn(r);
            } else if (startLooks < START_LOOKS.length) {
                handler.postDelayed(startLook, START_LOOKS[startLooks++]);
            }
        });
    }

    private long startFrom;                 // when that was
    private String pagePath;                // the page's address, without the site and what follows "?"

    /**
     * Where the pointer lands on what an arrow jumped to (pixels: its box, the pointer, the screen): its middle. On
     * something wide or tall (a banner) it keeps its column or row, so the next jump goes straight on; but not on a
     * video player: there it's the middle, where "play" is. (Its edges hold the player's own buttons and progress bar:
     * from below, the pointer used to land on them, and OK there skipped or muted instead of playing.)
     */
    static float[] landing(float left, float top, float right, float bottom, float px, float py,
                           float w, float h, float edge, boolean player) {
        float x = (left + right) / 2, y = (top + bottom) / 2;
        if (player) return new float[]{x, y};
        if (right - left > w * 0.4f) x = Math.max(left + edge, Math.min(right - edge, px));
        if (bottom - top > h * 0.4f) y = Math.max(top + edge, Math.min(bottom - edge, py));
        return new float[]{x, y};
    }

    /** The pointer onto what was jumped to (see landing), with the yellow outline: both glide there. */
    private void landOn(JSONObject r) {
        float w = root.getWidth(), h = root.getHeight(), edge = Ui.px(this, 40);
        float left = Math.max(0, (float) r.optDouble("l") * w), top = Math.max(0, (float) r.optDouble("t") * h);
        float right = Math.min(w, ((float) r.optDouble("l") + (float) r.optDouble("w")) * w);
        float bottom = Math.min(h, ((float) r.optDouble("t") + (float) r.optDouble("h")) * h);
        if (right <= left || bottom <= top || typing) return;
        int mine = ++landings, box = r.optInt("glide"), page = r.has("toY") ? Browser.GLIDE_MS : 0, glide = Math.max(box, page);
        // On a poster, a button or a row of a list the outline alone says where OK goes; on a big banner, with things of
        // its own in it, the pointer shows where.
        boolean small = bottom - top <= h * (right - left <= w * 0.4f ? 0.75f : 0.25f);
        ring.show(left, top, right, bottom, page, box);
        JSONObject look = r.optJSONObject("probe");
        ringOnPlayer = r.optBoolean("player") || (look != null && look.optBoolean("player"));
        keepRing();
        // A page still loading can push things about under the outline (pictures and adverts coming in above).
        if (clickLooks == 0) follow(LANDED_LOOKS, SystemClock.uptimeMillis() + glide);      // (after a click its own looks go on)
        if (look != null) {                                                     // glide.js looked at it already
            setKind(look);
            pointer.glideTo((float) r.optDouble("px") * w, (float) r.optDouble("py") * h, glide, small || r.optBoolean("player"));
            return;
        }
        float[] plain = landing(left, top, right, bottom, pointer.x(), pointer.y(), w, h, edge, false);
        float cx = (left + right) / 2, cy = (top + bottom) / 2;
        if (plain[0] == cx && plain[1] == cy) {
            settle(cx, cy, small);
            return;
        }
        // Something big: is its middle a video player? (Asked first, so the pointer goes there in one move.)
        browser.probe(cx, cy, true, p -> {
            if (mine != landings || arrowMoving) return;                              // moved on meanwhile
            if (p.optBoolean("player")) {
                ringOnPlayer = true;
                keepRing();
                setKind(p);
                pointer.glideTo(cx, cy, 0, true);
            } else {
                settle(plain[0], plain[1], small);
            }
        });
    }

    /** The pointer to (x, y), and the look a click there is judged by (links to other sites, "Sign out", near misses). */
    private void settle(float x, float y, boolean outlined) {
        pointer.glideTo(x, y, 0, outlined);
        browser.probe(x, y, true, this::setKind);
    }

    /** The pointer's look for what it is on (probe.js's answer). */
    private void setKind(JSONObject look) {
        String kind = look.optString("kind");
        pointerView.setKind("text".equals(kind) ? PointerView.TEXT : "click".equals(kind) ? PointerView.CLICK : PointerView.ARROW);
    }

    private final Runnable ringAway = () -> ring.hide();

    /** The outline stays, as in the TV's own menus: what OK does is always plain. Only on a player it goes after 8 seconds. */
    private void keepRing() {
        handler.removeCallbacks(ringAway);
        if (ringOnPlayer) handler.postDelayed(ringAway, 8000);
    }

    /** The outline goes. forget: the pointer moved on its own, so the next jump starts from the pointer. */
    private void hideRing(boolean forget) {
        handler.removeCallbacks(ringAway);
        ring.hide();
        if (forget) browser.jump(0, 0, "forget", false, false, null);
    }

    private void backTapped() {
        if (overlays.any()) {
            if (!overlays.top().onBack()) overlays.top().close();
        } else if (!browsing) {
            finish();
        } else if (zapping) {
            zapping = false;
            toaster.hide();
        } else if (actionMode != null) {
            actionMode.finish();
        } else if (nextShown) {
            nextDismissed = browser.url();                   // not again for this episode
            showNext(false);
        } else if (browser.isFullscreen()) {
            viewerLeftFullAt = SystemClock.uptimeMillis();
            browser.exitFullscreen();
        } else if (browser.isFilled()) {
            viewerLeftFullAt = SystemClock.uptimeMillis();
            noAutoFull.add(Hosts.site(browser.host()));     // the viewer didn't want it here
            browser.video("unfill", 0, null);
        } else if (layerOpen) {
            // A menu or a list is open over the page: Back closes that, not the page.
            layerOpen = false;
            int page = browser.pageNumber(), mine = presses;
            browser.closeLayer(had -> {
                if (page != browser.pageNumber() || !browsing) return;
                if (!had) {
                    pageBack();
                    return;
                }
                handler.postDelayed(() -> {
                    if (page != browser.pageNumber() || mine != presses || !onPage()) return;
                    browser.jumped(j -> {
                        if (j.has("l") && onPage() && mine == presses) landOn(j);
                    });
                }, 350);
            });
        } else {
            pageBack();
        }
    }

    /** To the page before this one, or My Websites. */
    private void pageBack() {
        if (browser.goBack()) {
            wentBack = true;
            backTo = "";
            long now = SystemClock.uptimeMillis();
            backsInARow = now - lastBack < 3000 ? backsInARow + 1 : 1;
            lastBack = now;
            if (backsInARow == 2) toaster.show("Tip: hold Back to go straight to My Websites.", 4000);
        } else {
            goHome();
        }
    }

    private boolean wentBack;               // Back went to an earlier page: it's on its way

    /** Back on a page: the outline goes to what was opened from it, so the next arrow carries on from there. */
    private void backWhereItWas() {
        backWhereItWas(5);
    }

    /** looksLeft: a page that loads again fills in its list a while after it's there. */
    private void backWhereItWas(int looksLeft) {
        int mine = presses, page = browser.pageNumber();
        handler.removeCallbacks(backLook);
        browser.cameBack(looksLeft < 4, r -> {            // (at first where the page is: it may still be going back there)
            if (!wentBack || !onPage() || mine != presses) return;          // the viewer moved on
            if (r.has("l")) {
                wentBack = false;
                if (!thisPage().equals(backTo)) {
                    backTo = thisPage();
                    backPresses = presses;
                    backUntil = SystemClock.uptimeMillis() + 5000;
                }
                landOn(r);
            } else if (looksLeft > 0 && page == browser.pageNumber()) {
                backLooks = looksLeft - 1;
                handler.postDelayed(backLook, 600);
            } else {
                wentBack = false;                       // not to be found: begin as on a new page
                hideRing(false);
                newStart(100);
            }
        });
    }

    private String backTo = "";             // the page Back came to last, and until when it may still be putting itself together
    private int backPresses;
    private long backUntil;

    /**
     * Just back on a page, what got the outline isn't there any more, or moved: a page often draws itself once more as it
     * comes back. Then what was opened from it is looked for again, before beginning anew at the page's first thing.
     */
    private boolean backAgain() {
        if (!thisPage().equals(backTo) || SystemClock.uptimeMillis() > backUntil || presses != backPresses) return false;
        if (!wentBack) {
            wentBack = true;
            backWhereItWas(4);
        }
        return true;
    }

    /** This page (some sites go from page to page without loading: the address too, without its #part). */
    private String thisPage() {
        return browser.pageNumber() + " " + browser.url().replaceFirst("#.*", "");
    }

    private int backLooks;
    private final Runnable backLook = () -> {
        if (wentBack && browsing) backWhereItWas(backLooks);
    };

    private void backHeld() {
        overlays.closeAll();
        if (browsing) goHome();
    }

    @Override
    public void onActionModeStarted(ActionMode mode) {
        super.onActionModeStarted(mode);
        actionMode = mode;
    }

    @Override
    public void onActionModeFinished(ActionMode mode) {
        super.onActionModeFinished(mode);
        if (actionMode == mode) actionMode = null;
    }

    // ------------------------------------------------------------ switching screens

    private void homeTapped() {
        if (browsing || overlays.any()) return;
        if (home.area() == HomeScreen.SEARCH) showSearch();
        else if (home.area() == HomeScreen.SETTINGS) showSettings();
        else if (home.selectedWatched() != null) carryOn(home.selectedWatched());
        else if (home.selected() >= store.sites.size()) addSite();
        else openSite(store.sites.get(home.selected()));
    }

    private void openSite(Site site) {
        // The usual-sites list (GitHub) says this site has a new address: ask now, as it's being opened (once a day
        // per move; the new address first). Not asked when the tile already went there by itself.
        SiteList.Move move = movedOnList(site);
        if (move != null && !store.askedLately("open " + site.id, move.to)) {
            store.asked("open " + site.id, move.to);                          // (Back: nothing opens)
            overlays.show(moveQuestion(move, "Open it at the new address?")
                    .choice(R.drawable.ic_refresh, "Open the new address", () -> {
                        follow(site, move.to, true);
                        openSite(site);
                    })
                    .choice(R.drawable.ic_language, "Open the old address", () -> openTile(site)));
            return;
        }
        openTile(site);
        checkListOnOpen(site);
    }

    private void openTile(Site site) {
        open(site.url, site.name);
        openedTile = site;
        openedTileAt = SystemClock.uptimeMillis();
        triedAddresses.clear();
        triedAddresses.add(Hosts.plain(site.host()));
    }

    /** This tile's site has another address on the usual-sites list (or null). */
    private SiteList.Move movedOnList(Site site) {
        if (site.id == null) return null;
        List<SiteList.Move> moves = store.usual.moved(java.util.Collections.singletonList(site));
        return moves.isEmpty() ? null : moves.get(0);
    }

    private Sheet moveQuestion(SiteList.Move m, String question) {
        return new Sheet(this, Ui.icon(this, R.drawable.ic_link, getColor(R.color.focus)), m.tile.name + " has a new address",
                Hosts.plain(m.tile.host()) + "  \u2192  " + Hosts.plain(String.valueOf(SiteList.host(m.to))) + "\n" + question);
    }

    /**
     * A usual site's tile was opened: GitHub's newest list too (unless read in the last 5 minutes), in the background so
     * the page doesn't wait. If the site moved there since, ask over its page (never over a video filling the TV).
     */
    private void checkListOnOpen(Site site) {
        long now = SystemClock.uptimeMillis();
        if (site.id == null || (listReadAt != 0 && now - listReadAt < 5 * 60000)) return;
        listReadAt = now;
        new Thread(() -> {
            String text = SiteList.download();
            handler.post(() -> {
                if (!isFinishing() && text != null) listReadOnOpen(site, text);
            });
        }, "site list").start();
    }

    private void listReadOnOpen(Site site, String text) {
        if (!store.usual.use(text)) return;                 // the same as before (or not a list)
        store.saveList(text);
        listReadAt = 0;                                     // My Websites brings in new sites when it shows next
        SiteList.Move m = movedOnList(site);
        if (m == null || !browsing || overlays.any() || browser.isVideoMode()) return;
        if (!Hosts.sameSite(browser.host(), site.host()) || store.askedLately("open " + site.id, m.to)) return;
        store.asked("open " + site.id, m.to);
        android.util.Log.i("KBrowser", "the list moved " + site.host() + " while it opened");
        overlays.show(moveQuestion(m, "Go there now? My Websites will remember it.")
                .choice(R.drawable.ic_refresh, "Go to the new address", () -> {
                    follow(site, m.to, true);
                    browser.load(site.url);
                })
                .choice(R.drawable.ic_close, "Stay here", () -> {}));
    }

    /**
     * Streaming sites move to new addresses and forward visitors there (crackstreams.mx to crackstreams.sc).
     * When a tile's site does that by itself, right after the tile opened it (no click on the way), and the new
     * address has the same name (or is one of the site's addresses on the usual-sites list), the tile moves there
     * too, with its saved sign-in, so it keeps working once the old address is gone. The same when one of its other
     * addresses opened because its own didn't (tryOtherAddress).
     */
    private void checkTileMoved(String url) {
        Site tile = openedTile;
        if (tile == null || !browsing) return;
        if (lastClick != 0 || SystemClock.uptimeMillis() - openedTileAt > 20000) {    // the viewer took over
            openedTile = null;
            return;
        }
        String now = Uri.parse(url).getHost(), was = tile.host();
        if (now == null || was.isEmpty() || Hosts.sameSite(now, was)) return;          // not (yet) somewhere else
        SiteList.Usual usual = store.usual.get(tile.id);
        boolean listed = usual != null && usual.at(now);
        boolean sameName = Hosts.label(now).equals(Hosts.label(was)) && Hosts.label(now).length() >= 4;
        if (!listed && !sameName) return;      // another site (an ad's page on the way, the last page finishing)
        openedTile = null;
        boolean tried = triedAddresses.size() > 1;
        follow(tile, url, false);
        toaster.show(tried ? tile.name + " didn't open at " + Hosts.plain(was) + ", but did at " + Hosts.plain(now)
                + ". My Websites now opens it there." : tile.name + " has moved to " + Hosts.plain(now)
                + ". My Websites now opens it there.", 5500);
    }

    /**
     * A usual site's tile that doesn't open at its address (no such site any more, no answer): its other
     * addresses on the list, in turn (checkTileMoved moves the tile to the one that opens). False when none is left.
     */
    private boolean tryOtherAddress(String url) {
        Site tile = openedTile;
        SiteList.Usual usual = tile == null ? null : store.usual.get(tile.id);
        String failed = Uri.parse(url).getHost();
        if (usual == null || failed == null || lastClick != 0 || !browsing) return false;
        triedAddresses.add(Hosts.plain(failed));
        for (String address : usual.addresses()) {
            String host = SiteList.host(address);
            if (host == null || !triedAddresses.add(Hosts.plain(host))) continue;
            android.util.Log.i("KBrowser", "didn't open: " + failed + ", trying " + host);
            openedTileAt = SystemClock.uptimeMillis();
            toaster.note("Trying " + Hosts.plain(host) + "\u2026");
            browser.load(address);
            return true;
        }
        return false;
    }

    /** A tile goes to a new address, with its saved sign-ins (unless the new place has its own) and its picture. */
    private void follow(Site tile, String to, boolean whole) {
        String was = tile.host();
        tile.url = SiteList.moveTo(tile.url, to, whole);
        SiteList.Usual usual = store.usual.get(tile.id);
        if (usual != null) tile.listed = usual.address;      // where the list said it was: no question about it now
        String now = tile.host();
        if (!Hosts.plain(now).equals(Hosts.plain(was)) && vault.forHost(now).isEmpty()) {
            for (Vault.Login l : vault.forHost(was)) vault.save(Hosts.plain(now), l.user, l.pass, l.auto);
        }
        int index = store.sites.indexOf(tile);
        store.save();
        if (index >= 0) home.show(store.sites, index);
        icons.fetch(tile.url, now);
        android.util.Log.i("KBrowser", "tile moved: " + was + " -> " + now);
    }

    // ------------------------------------------------------------ the usual sites' list

    /** Reads the usual sites' list on GitHub (at most once a minute), then brings My Websites up to date with it. */
    private void refreshList() {
        long now = SystemClock.uptimeMillis();
        if (listReadAt != 0 && now - listReadAt < 60000) {
            handler.postDelayed(() -> {
                askAboutMoves();
                checkForUpdate(false);
            }, 500);
            return;
        }
        listReadAt = now;
        new Thread(() -> {
            String text = SiteList.download();
            handler.post(() -> {
                if (isFinishing()) return;
                if (text != null && store.usual.use(text)) store.saveList(text);
                settleTiles();
                askAboutMoves();
                checkForUpdate(false);
            });
        }, "site list").start();
    }

    /** New usual sites appear on My Websites, ones taken off the list go; tiles of usual sites become known as them. */
    private void settleTiles() {
        int before = store.sites.size();
        if (!store.settle()) return;
        home.show(store.sites, Math.max(0, Math.min(home.selected(), Math.min(before, store.sites.size()) - 1)));
        for (Site s : store.sites) if (s.id != null) icons.fetch(s.url, s.host());
    }

    /** The usual sites whose address changed on the list: asked once a day, on My Websites, Update first. */
    private void askAboutMoves() {
        if (browsing || overlays.any()) return;
        List<SiteList.Move> moves = new java.util.ArrayList<>();
        for (SiteList.Move m : store.usual.moved(store.sites)) if (!store.askedLately(m.tile.id, m.to)) moves.add(m);
        if (moves.isEmpty()) return;
        StringBuilder lines = new StringBuilder();
        for (SiteList.Move m : moves) {
            store.asked(m.tile.id, m.to);                                  // (Back counts as "Not now")
            lines.append(m.tile.name).append(":  ").append(Hosts.plain(m.tile.host())).append("  \u2192  ")
                    .append(Hosts.plain(String.valueOf(SiteList.host(m.to)))).append('\n');
        }
        lines.append("Update My Websites so ").append(moves.size() == 1 ? "it keeps" : "they keep").append(" working?");
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_link, getColor(R.color.focus)),
                moves.size() == 1 ? "A website has a new address" : "Websites have new addresses", lines.toString())
                .choice(R.drawable.ic_refresh, "Update", () -> {
                    for (SiteList.Move m : moves) follow(m.tile, m.to, true);
                    toaster.show(moves.size() == 1 ? "Updated." : "Updated all " + moves.size() + ".", 2500);
                })
                .choice(R.drawable.ic_close, "Not now", () -> {}));
    }

    // ------------------------------------------------------------ updates

    private static final long UPDATE_LOOK_MS = 15 * 60000L;
    private Updater.Release newer;          // a newer KTV, when the last look found one
    private long updateReadAt;              // when that look was (0: none yet since KTV was opened)

    /**
     * Is there a newer KTV (Updater)? Looked at whenever KTV is opened, and when My Websites shows again a while later;
     * from Settings ("Check for updates"), at once, saying so when there's nothing new. A look that failed (no internet)
     * doesn't count: the next time My Websites shows, it looks again.
     */
    private void checkForUpdate(boolean asked) {
        long now = SystemClock.elapsedRealtime();
        if (!asked && updateReadAt != 0 && now - updateReadAt < UPDATE_LOOK_MS) {
            offerWaiting();
            return;
        }
        new Thread(() -> {
            Updater.Release r = Updater.latest();
            handler.post(() -> {
                if (!isFinishing()) updateRead(r, now, asked);
            });
        }, "update check").start();
    }

    /** What that look found: the newest release, or null when it couldn't be read. */
    private void updateRead(Updater.Release r, long at, boolean asked) {
        if (r != null) {
            updateReadAt = at;
            newer = r.code > Updater.installed(this) ? r : null;
        }
        if (!asked) offerWaiting();
        else if (r == null) toaster.show("Couldn't check for updates. Try again when the TV is online.", 4000);
        else if (newer == null) toaster.show("KTV is up to date (" + version() + ").", 3000);
        else offerUpdate(newer);
    }

    private final Runnable offerLater = this::offerWaiting;

    /**
     * Asks about the newer KTV, on My Websites with nothing else open; if a website is open by now, once the viewer is
     * back here. Not about a version they skipped, nor within a day of the last time. And not under a press of OK that
     * was meant for a tile: a moment after the last key.
     */
    private void offerWaiting() {
        handler.removeCallbacks(offerLater);
        if (newer == null || updating || browsing || overlays.any()) return;
        if (store.number("updateSkipped", 0) >= newer.code || store.askedLately("ktv update", newer.name)) return;
        long quiet = SystemClock.uptimeMillis() - lastActive;
        if (quiet < 1500) {
            handler.postDelayed(offerLater, 1550 - quiet);
            return;
        }
        store.asked("ktv update", newer.name);
        offerUpdate(newer);
    }

    private void offerUpdate(Updater.Release r) {
        String text = "KTV " + r.name + " (this TV has " + version() + ")." + (r.notes.isEmpty() ? "" : "\n" + r.notes)
                + "\nKTV closes to update: open it again after. Your websites and saved sign-ins stay.";
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_refresh, getColor(R.color.focus)), "A new KTV is ready", text)
                .choice(R.drawable.ic_refresh, "Update now", () -> updateNow(r))
                .choice(R.drawable.ic_undo, "Remind me tomorrow", () -> {})
                .choice(R.drawable.ic_close, "Skip this version", () -> {
                    store.set("updateSkipped", r.code);
                    toaster.show("Skipped KTV " + r.name + ". You can still get it in Settings > Check for updates.", 5000);
                }));
    }

    private void updateNow(Updater.Release r) {
        if (Updater.mayInstall(this)) {
            downloadAndInstall(r);
            return;
        }
        // The first time: Android's own setting that lets KTV install apps (its updates).
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_shield, getColor(R.color.focus)), "Allow KTV to update itself",
                "The TV's settings open next. Turn on \"Allow from this source\" for KTV, then press Back.")
                .choice(R.drawable.ic_settings, "Open the TV's settings", () -> {
                    waitingRelease = r;
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException e) {           // (some TVs keep it elsewhere)
                        toaster.show("In the TV's settings, go to Apps > Security & restrictions > Unknown sources and turn on KTV. "
                                + "Then in KTV: Settings > Check for updates.", 9000);
                    }
                })
                .choice(R.drawable.ic_close, "Not now", () -> {}));
    }

    /** Gets the new KTV and hands it to Android's installer, which asks once more ("Update"). */
    private void downloadAndInstall(Updater.Release r) {
        if (updating) return;
        updating = true;
        toaster.show("Downloading KTV " + r.name + "\u2026", 60000);
        new Thread(() -> {
            java.io.File apk = Updater.download(this, r);
            boolean handed = false;
            if (apk != null) {
                try {
                    Updater.install(this, apk);
                    handed = true;
                } catch (java.io.IOException e) {
                    android.util.Log.w("KBrowser", "update: install failed", e);
                }
            }
            boolean ok = handed;
            handler.post(() -> {
                updating = false;
                toaster.hide();
                if (!ok) toaster.show("The update didn't download. Try again later in Settings > Check for updates.", 5000);
            });
        }, "update").start();
    }

    /** The usual sites hidden from My Websites, each one click from coming back. */
    private void showHidden() {
        Sheet s = new Sheet(this, Ui.icon(this, R.drawable.ic_visibility_off, getColor(R.color.focus)), "Hidden websites",
                "Choose one to put it back on My Websites.");
        for (String id : store.hidden()) {
            SiteList.Usual usual = store.usual.get(id);
            if (usual != null) s.choice(R.drawable.ic_add, "Show " + usual.name, () -> showUsual(usual));
        }
        overlays.show(s);
    }

    private void showUsual(SiteList.Usual usual) {
        store.unhide(usual.id);
        Site tile = store.find(usual.id);
        if (tile == null) {
            tile = new Site(usual.name, usual.address, usual.id, usual.address);
            store.sites.add(tile);
        }
        saveAndShow(store.sites.indexOf(tile));
        icons.fetch(tile.url, tile.host());
        toaster.show(usual.name + " is back on My Websites.", 3000);
    }

    /** A Continue watching tile: the page again, and its video full screen from where it got to. */
    private void carryOn(Watched.Entry entry) {
        open(entry.url, Hosts.plain(entry.host()));
        lastClick = SystemClock.uptimeMillis();            // as if its video was picked: it fills the TV when it plays
        Bitmap frame = frames.get(entry.url);
        if (frame == null || !browsing) return;
        // The show, where it got to, until its video plays (as Netflix does), not only until the page's first paint
        // (kisskh's is an empty white page); at most 10 seconds, and any key takes it away.
        loading.showCover(Loading.still(this, frame), 384, 216, entry.title, openedFrom);
        stillUp = true;
        handler.removeCallbacks(stillAway);
        handler.postDelayed(stillAway, 10000);
    }

    private android.graphics.RectF openedFrom;             // the tile's card on the screen, when a tile was opened

    private static final int DRAWN_AT_MOST_MS = 4000, DRAWN_AT_MOST_KNOWN_MS = 9000;   // (known: one of the usual sites)
    private long openedAt, paintedAt;                          // when the site was opened, and first painted anything
    private final Runnable uncoverSoon = this::uncover;

    /**
     * "Opening…" goes once the page has something to show: a site that fills itself in by script paints an empty page
     * first (kisskh: a white one, glaring in a dark room). At most a few seconds after that first paint.
     */
    private void uncover() {
        handler.removeCallbacks(uncoverSoon);
        if (stillUp || !browsing) return;                      // the show's picture is up: the pointer comes with the page
        if (!loading.covering() || SystemClock.uptimeMillis() - paintedAt > (browser.knownSite() ? DRAWN_AT_MOST_KNOWN_MS : DRAWN_AT_MOST_MS)) {
            // (Only when the page itself said so just now: one too busy to answer isn't empty.)
            if (loading.covering() && browser.knownSite() && SystemClock.uptimeMillis() - saidEmptyAt < 2000 && stayedEmpty()) return;
            uncoverNow();
            return;
        }
        handler.postDelayed(uncoverSoon, 700);                 // (a page too busy to answer is asked again)
        browser.drawn(yes -> {
            if (stillUp || !browsing || !loading.covering()) return;
            handler.removeCallbacks(uncoverSoon);
            if (yes) {
                uncoverNow();
            } else {
                saidEmptyAt = SystemClock.uptimeMillis();
                handler.postDelayed(uncoverSoon, 150);
            }
        });
    }

    private long saidEmptyAt;               // when the page last said it has nothing to show
    private static final int NOT_OPEN_MS = 14000;             // (the cover goes by itself at 15 seconds)
    /** "Opening…" has been up for long. Not a thing painted yet: not to be shown, a black screen that stays. */
    private final Runnable openedLongAgo = () -> {
        if (!browsing || stillUp || !loading.covering()) return;
        if (paintedAt != 0 || !browser.knownSite() || overlays.any() || !stayedEmpty()) uncoverNow();
    };
    private Sheet notLoading;               // the viewer was told the page shows nothing; gone when it does after all
    private boolean emptyBefore;            // this website was loaded again already because its page stayed empty

    /**
     * One of the usual websites loaded, but shows nothing (it has a bad moment: its page asks for its lists and gets none).
     * Loaded once more by itself; empty again, the viewer is told, instead of looking at a black screen. True: not to be shown.
     */
    private boolean stayedEmpty() {
        String host = Hosts.plain(browser.host());
        android.util.Log.i("KBrowser", "empty page: " + host + (emptyBefore ? " again" : ", loading it again"));
        if (!emptyBefore) {
            emptyBefore = true;
            paintedAt = 0;
            toaster.note("Trying again\u2026");
            browser.reload();
            handler.removeCallbacks(openedLongAgo);
            handler.postDelayed(openedLongAgo, NOT_OPEN_MS);      // (whatever comes of it)
            loading.stayUp(NOT_OPEN_MS + 1000);
            return true;
        }
        uncoverNow();
        if (overlays.any()) return true;
        notLoading = new Sheet(this, Ui.icon(this, R.drawable.ic_wifi_off, getColor(R.color.focus)), host + " isn't loading",
                "It shows nothing right now. It's usually back in a few minutes. If other websites don't open either, restart KTV.")
                .choice(R.drawable.ic_refresh, "Try again", browser::reload)
                .choice(R.drawable.ic_home, "My Websites", this::goHome)
                .choice(R.drawable.ic_undo, "Restart KTV", () -> Reset.restart(this, Reset.KEEP_ALL))
                .whenClosed(() -> notLoading = null);
        overlays.show(notLoading);
        return true;
    }

    private void uncoverNow() {
        if (loading.covering()) {
            long now = SystemClock.uptimeMillis();
            android.util.Log.i("KBrowser", "opened in " + (now - openedAt) + " ms (painted after " + (paintedAt - openedAt) + ")");
        }
        handler.removeCallbacks(uncoverSoon);
        handler.removeCallbacks(openedLongAgo);
        loading.hideCover();
        if (fresh) newStart(100);
        // The pointer only where nothing gets the outline (it would blink in the middle of the page first).
        if (showPointerSoon) handler.postDelayed(pointerSoon, fresh ? 1000 : 0);
        showPointerSoon = false;
    }

    private final Runnable pointerSoon = () -> {
        if (onPage() && !ring.isOn() && !pointer.isVisible()) pointer.showAt(0.5f, 0.5f);
    };

    private void dropStill() {
        if (!stillUp) return;
        stillUp = false;
        handler.removeCallbacks(stillAway);
        loading.hideCover();
        if (showPointerSoon && browsing && !browser.isVideoMode() && !overlays.any()) pointer.showAt(0.5f, 0.5f);
        showPointerSoon = false;
    }

    /** Continue watching on My Websites, with its pictures (those of pages no longer in it go). */
    private void showWatched() {
        watched.dropOver(browser::onlyLive);
        frames.keepOnly(watchedPages());
        home.setWatched(watched.all());
    }

    private List<String> watchedPages() {
        List<String> urls = new ArrayList<>();
        for (Watched.Entry e : watched.all()) urls.add(e.url);
        return urls;
    }

    /**
     * Now and then while a video fills the TV and plays, a moment of it for Continue watching (once a minute, so the
     * picture is about where it got to). Drawn by the page from the video itself (Frames.PAGE_PICTURE): nothing of
     * the app's or the page's on top of it is in it.
     */
    private void keepFrame(JSONObject s) {
        if (!browsing || !browser.isVideoMode() || !s.optBoolean("found") || !s.optBoolean("playing")) return;
        long now = SystemClock.uptimeMillis();
        String url = browser.url();
        if (now - videoModeAt < 12000 || (url.equals(frameOf) && now - frameAt < 60000)) return;
        boolean listed = false;
        for (Watched.Entry e : watched.all()) listed |= e.url.equals(url);
        if (!listed) return;
        frameAt = now;                                  // asked: not again for a minute, whatever the answer
        frameOf = url;
        // Drawn by the page from the video itself: nothing of the app or the page on top of it is in the picture.
        browser.picture(data -> {
            if (url.equals(browser.url())) frames.offer(url, data, kept -> { });
        });
    }

    private void open(String url, String name) {
        stillUp = false;                        // (carrying on puts it back, after this)
        handler.removeCallbacks(stillAway);
        handler.removeCallbacks(uncoverSoon);
        resetButtons();
        toaster.hide();
        autoFullDone = false;
        lastClick = 0;
        watchUntil = 0;
        if (browsing) {
            browser.load(url);
            return;
        }
        try {
            browser.open(url);
        } catch (RuntimeException e) {
            // Happens only when the TV's "Android System WebView" is missing or being updated.
            toaster.show("The TV can't open websites right now. Try again in a minute.", 6000);
            return;
        }
        browsing = true;
        openedFrom = url.equals(home.chosenUrl()) ? home.card() : null;
        home.view.setVisibility(View.GONE);
        String host = Uri.parse(url).getHost();
        loading.showCover(HomeScreen.picture(this, icons.get(host == null ? "" : host), name, 0xFF8A6FA8, 96), name, openedFrom);
        pointerView.setKind(PointerView.ARROW);
        showPointerSoon = true;                 // when the page appears
        pointer.toMiddle();
        openedAt = SystemClock.uptimeMillis();
        paintedAt = 0;
        emptyBefore = false;
        handler.removeCallbacks(openedLongAgo);
        handler.postDelayed(openedLongAgo, NOT_OPEN_MS);
        // The way back to My Websites is easy to forget: remind the first few times.
        int shown = store.number("help_count", store.on("help_shown", false) ? 1 : 0);
        if (shown < 5) {
            store.set("help_count", shown + 1);
            toaster.show(shown == 0 ? getString(R.string.browse_help) + "\nAt the top of a page, press Up for the menu."
                    : "Hold Back to go back to My Websites.", shown == 0 ? 11000 : 4500);
        }
    }

    private void goHome() {
        resetButtons();            // a button still held must not act on the start screen
        skips.cancel();
        seenVideo = null;
        browsing = false;
        zapping = false;
        overlays.closeAll();
        pointer.stop();
        hud.hide();
        loading.stop();
        if (actionMode != null) actionMode.finish();
        pendingLogin = null;
        browser.close();
        media.clear();
        hideRing(false);
        showNext(false);
        showWatched();
        toaster.hide();
        root.setKeepScreenOn(false);
        home.view.setVisibility(View.VISIBLE);
        home.refresh();
        refreshList();
        home.arrive();
        handler.postDelayed(this::prepareBrowser, 1500);
    }

    // ------------------------------------------------------------ pointer and video

    private final class PointerEvents implements Pointer.Listener {
        @Override
        public void onRest(float x, float y) {
            if (!browsing || browser.isFullscreen()) return;
            browser.probe(x, y, ring.isOn(), MainActivity.this::setKind);
        }

        @Override
        public void onPushTop(float x, float y) {
            if (!browsing || browser.isFullscreen() || overlays.any()) return;
            browser.probe(x, y, false, p -> {
                if (!p.optBoolean("canUp") && browsing && !overlays.any()) showBar();
            });
        }
    }

    /** True while a video fills the screen and the pointer is hidden: buttons control the video. */
    private boolean remoteMode() {
        return browsing && browser.isVideoMode() && videoReachable && !pointer.isVisible();
    }

    private void videoArrow(KeyEvent event, int arrow) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return;
        if (arrow == Pointer.LEFT) {
            videoSeek(-1, event.getRepeatCount());
        } else if (arrow == Pointer.RIGHT) {
            videoSeek(1, event.getRepeatCount());
        } else if (event.getRepeatCount() > 0) {
            return;
        } else if (!browser.isFullscreen()) {
            hud.hide();
            pointer.showAt(0.5f, 0.8f);         // for the website's own video buttons
        } else if (arrow == Pointer.UP) {
            showBar();                          // only the video is on screen: there are no site buttons
        } else {
            browser.video("state", 0, s -> hud.show(0, "", s, 5000));
        }
    }

    private void videoToggle() {
        if (nextShown) {                                   // the Next episode button is the one chosen
            nextEpisode();
            return;
        }
        browser.video("state", 0, now -> {
            if (now.optBoolean("found") && now.optBoolean("playing") && now.optBoolean("muted")) {
                // Playing without sound: OK gives it sound first. Pausing it is almost never what was meant.
                browser.video("sound", 0, s -> {
                    if (browser.isVideoMode()) hud.show(R.drawable.ic_volume_up, "Sound on", s, 2000);
                });
                return;
            }
            browser.video("toggle", 0, s -> {
                if (!s.optBoolean("found")) return;
                boolean playing = s.optBoolean("playing");
                if (!browser.isVideoMode()) return;
                if (playing) hud.show(R.drawable.ic_play_arrow, "", s, 1500);
                else hud.paused(s);                        // stays, so a paused show never looks frozen
            });
        });
    }

    private void videoSeek(int direction, int repeat) {
        skips.press(direction, repeat);
    }

    private void videoCommand(String command, int number, int icon, String text) {
        browser.video(command, number, s -> {
            sawVideo(s);
            if (s.optBoolean("found") && browser.isVideoMode()) hud.show(icon, text, s, 2200);
        });
    }

    private void sawVideo(JSONObject s) {
        if (!s.optBoolean("found")) return;
        seenVideo = s;
        seenVideoAt = SystemClock.uptimeMillis();
    }

    /** Where the video will be after a gathered jump of this many seconds (for the progress bar meanwhile). */
    private JSONObject landing(int seconds) {
        JSONObject s = new JSONObject();
        if (seenVideo == null) return s;
        double length = seenVideo.optDouble("length", 0), time = seenVideo.optDouble("time", 0);
        if (seenVideo.optBoolean("playing")) time += (SystemClock.uptimeMillis() - seenVideoAt) / 1000.0;
        try {
            s.put("length", length);
            s.put("live", seenVideo.optBoolean("live"));
            s.put("time", length > 0 ? Math.max(0, Math.min(length, time + seconds)) : 0);
        } catch (org.json.JSONException e) {
            // plain numbers can't fail
        }
        return s;
    }

    /** A video just started or stopped filling the screen. */
    private void videoModeChanged() {
        hideRing(false);
        if (browser.isVideoMode()) {
            toaster.hideNote();
            dropStill();
            videoModeAt = SystemClock.uptimeMillis();
            noteWatched(browser.url(), 1500);
            resumeIfWatchedBefore(0);
            handler.removeCallbacks(nextCheck);
            handler.postDelayed(nextCheck, 2000);
        } else {
            showNext(false);
            fullEndedAt = SystemClock.uptimeMillis();
        }
        handler.removeCallbacks(refreshMediaSoon);
        handler.postDelayed(refreshMediaSoon, 1000);
        pointer.touchCancel();
        hud.hide();
        if (!browser.isVideoMode()) {
            videoReachable = false;
            pointer.setHideAfter(8000);
            if (browsing && !overlays.any()) {
                pointer.showAt(0.5f, 0.5f);
                // Back on the page: onto its player, outlined, so OK plays it full screen again (the pointer used
                // to be in the middle of the screen, often beside the player's play button).
                handler.postDelayed(() -> {
                    if (!browsing || overlays.any() || browser.isVideoMode() || arrowMoving) return;
                    browser.mainPlayer(p -> {
                        if (p.has("l") && browsing && !overlays.any() && !browser.isVideoMode()) landOn(p);
                    });
                }, 450);
            }
            return;
        }
        pointer.setHideAfter(3500);
        hud.setTitle(Hosts.name(browser.title(), browser.host(), browser.url()), Hosts.plain(browser.host()));
        if (browser.isFullscreen()) hud.setHints("OK", "Play or pause", "\u25c0 \u25b6", "Skip 10 seconds", "\u25b2", "Menu", "Back", "Exit full screen");
        else hud.setHints("OK", "Play or pause", "\u25c0 \u25b6", "Skip 10 seconds", "\u25b2 \u25bc", "Pointer", "Hold OK", "Menu", "Back", "Exit full screen");
        reachVideo(0);
    }

    /**
     * For Continue watching: a video that fills the TV and really plays. (It used to count from the moment it filled
     * the TV: games that never started, "Could not play video", were kept to carry on with.) One the app can't see
     * into counts once it has filled the TV for a while.
     */
    private void noteWatched(String url, int ms) {
        long from = videoModeAt;
        handler.postDelayed(() -> {
            if (!browsing || !browser.isVideoMode() || videoModeAt != from || !url.equals(browser.url())) return;
            browser.video("state", 0, s -> {
                if (videoModeAt != from || !browser.isVideoMode() || !url.equals(browser.url())) return;
                boolean unseen = !s.optBoolean("found") && SystemClock.uptimeMillis() - from > 20000;
                if (unseen || (s.optBoolean("found") && s.optBoolean("playing") && s.optDouble("time") > 0)) {
                    watched.note(url, Hosts.name(browser.title(), browser.host(), url));
                    saveProgress(s);
                } else {
                    noteWatched(url, 3000);
                }
            });
        }, ms);
    }

    /**
     * Can the app work the full-screen video (play, pause, skip)? If not, the pointer stays, on the play button. Asked
     * again twice: a video in a frame can answer late (PPV's, after picking another stream: the pointer stayed over the
     * game, and OK went to the site's own player, with no bar).
     */
    private void reachVideo(int tries) {
        int mode = ++reachTries;
        browser.video("state", 0, s -> {
            if (mode != reachTries || !browser.isVideoMode()) return;
            videoReachable = s.optBoolean("found");
            if (!videoReachable) {                 // can't control it: keep the pointer, on the play button
                if (tries == 0) pointer.showAt(0.5f, 0.5f);
                if (tries < 2) handler.postDelayed(() -> {
                    if (mode == reachTries && browser.isVideoMode() && !videoReachable) reachVideo(tries + 1);
                }, 1200);
                return;
            }
            pointer.stop();
            hud.show(0, "", s, 5000);
        });
    }

    private void fullScreenVideo() {
        fullScreenVideo(false);
    }

    /** `auto`: the app's own decision, not the viewer's: with nothing to fill the TV with (an ad layer's video went), say nothing and look again. */
    private void fullScreenVideo(boolean auto) {
        browser.fullScreen(pointer, ok -> {
            if (ok) return;
            if (auto) autoFullDone = false;
            else toaster.show(browser.emptyPlayer() ? "There's no video to play here yet." : "There's no video on this page.", 3000);
        });
    }

    /** Leaves real full screen and stretches the site's own player instead, with its buttons. */
    private void showSiteButtons() {
        browser.exitFullscreen();
        browser.video("fill", 0, s -> pointer.showAt(0.5f, 0.8f));
    }

    /** Plays the page's video with the TV's own player, without the page. */
    private void tvPlayer() {
        // Ad layers first (the Apple TV sweeps them before anything fills the TV): one can play a video of its own.
        browser.clearAds(gone -> browser.video("state", 0, s -> {
            Streams.Stream found = pickStream(s, browser.stream(), browser.earlierStream(), browser.url());
            if (found == null) {
                toaster.show(s.optBoolean("empty") ? "There's no video to play here yet."
                        : "Start the video on the page first, then open the TV player.", 4500);
                return;
            }
            int at = s.optBoolean("live") ? 0 : (int) s.optDouble("time", 0);
            viewerLeftFullAt = SystemClock.uptimeMillis();
            browser.video("pause", 0, null);
            browser.exitFullscreen();
            browser.video("unfill", 0, null);
            Streams.Stream asked = found;
            String page = browser.url(), title = Hosts.name(browser.title(), browser.host(), browser.url()), site = Hosts.plain(browser.host());
            new Thread(() -> {
                // A stream hidden in pictures (StreamEast's games) is given to the player unwrapped (StreamUnwrap);
                // any other goes as it is. At most a few seconds for the check.
                Streams.Stream stream = unwrapped(asked, page);
                handler.postDelayed(() -> {
                    if (!browsing || overlays.any()) return;
                    TvPlayer player = new TvPlayer(this, stream, at > 5 ? at : 0, problem -> {
                        if (browsing) browser.onStart();
                        if (problem != null) toaster.show(problem, 4500);
                    });
                    player.setTitle(title, site);
                    overlays.show(player);
                    browser.onStop();           // the page rests while the TV player works
                }, 250);
            }, "stream check").start();
        }));
    }

    /**
     * Which stream the TV player plays. The page's video playing an address of its own is the surest (a stream seen
     * may be an ad's clip); then the stream seen at this address. One seen before the page changed its address by
     * script (kisskh, from one show to the next) only while a video still plays: otherwise the TV player played the
     * last show on the new show's page (the Apple TV's 1.9.8).
     */
    static Streams.Stream pickStream(JSONObject state, Streams.Stream now, Streams.Stream earlier, String pageUrl) {
        String src = state.optString("src");
        if (!src.isEmpty()) {
            if (now != null && src.equals(now.uri.toString())) return now;          // the same, with its headers
            if (earlier != null && src.equals(earlier.uri.toString())) return earlier;
            Streams.Stream own = new Streams.Stream();
            own.uri = Uri.parse(src);
            String path = own.uri.getPath();
            own.playlist = path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".m3u8");
            own.headers.put("Referer", pageUrl);
            return own;
        }
        if (now != null) return now;
        return state.optBoolean("playing") ? earlier : null;
    }

    /** The stream, or when its pieces are pictures, one for this app's own little server that unwraps them. */
    private static Streams.Stream unwrapped(Streams.Stream s, String pageUrl) {
        java.util.Map<String, String> headers = new java.util.HashMap<>(s.headers);
        if (!headers.containsKey("Referer")) headers.put("Referer", pageUrl);
        String local = StreamUnwrap.get().check(s.uri.toString(), headers,
                url -> android.webkit.CookieManager.getInstance().getCookie(url));
        if (local == null) return s;
        Streams.Stream copy = new Streams.Stream();
        copy.uri = Uri.parse(local);
        copy.playlist = true;
        return copy;
    }

    /** "Remove something": the next OK hides what the pointer is on. */
    private void startZap() {
        zapping = true;
        pointer.showAt(0.5f, 0.5f);
        toaster.show("Move to what you want to hide and press OK. Press Back to cancel.", 8000);
    }

    private void zap() {
        zapping = false;
        browser.zap(pointer.x(), pointer.y(), what -> toaster.show(what.isEmpty() ? "That can't be hidden."
                : what.trim().isEmpty() ? "Hidden for now." : "Hidden. To bring it back, open the menu and choose More.", 4000));
    }

    /**
     * After a click, or on a page opened by a click: if a big video starts, fill the TV with it.
     * Video pages often start muted and half off the screen; there the sound is switched on too.
     */
    /** Looks for the chosen video now and then, for half a minute after a click. */
    private final Runnable autoFullCheck = this::autoFullScreen;

    private long watchUntil, autoFullAt;
    private String clickedOnPage = "";      // the page the last click was on

    /** Starts looking for the chosen video, for 30 seconds after the click or 20 after the page came. */
    private void watchForVideo(int firstLook) {
        long now = SystemClock.uptimeMillis();
        if (now - lastClick > 30000 && !carrying(now)) return;          // nobody picked anything here
        watchUntil = Math.max(watchUntil, Math.max(Math.max(lastClick, nextAt) + 30000, now + 20000));
        handler.removeCallbacks(autoFullCheck);
        handler.postDelayed(autoFullCheck, firstLook);
    }

    private void autoFullScreen() {
        if (!store.on("autofull", true) || !browsing || browser.isVideoMode() || overlays.any()) return;
        // A click right on a video means "I want to watch this", even after leaving full screen
        // once, on short or silent clips, and on sites where full screen was turned down before.
        // (On this page: Miruro's "Watch now" lies over a moving picture, and its show's own video then wasn't started.)
        boolean picked = browser.clickedPlayer() && lastClick > autoFullAt && thisPage().equals(clickedOnPage);
        if (autoFullDone && !picked) return;
        if (noAutoFull.contains(Hosts.site(browser.host())) && !picked) return;
        long now = SystemClock.uptimeMillis();
        // A viewer who hasn't touched the remote since the click is still waiting for the video.
        boolean waiting = (lastClick > 0 && lastKeyDown <= lastClick && now - lastClick < 60000) || carrying(now);
        if (now > watchUntil && !waiting) return;
        // Look again soon: players on busy pages can take a while to get going. (Often at first, so the video fills the
        // TV as it starts, not a second and a half later.)
        handler.removeCallbacks(autoFullCheck);
        handler.postDelayed(autoFullCheck, now - Math.max(lastClick, nextAt) < 15000 ? 600 : 1500);
        browser.video("state", 0, s -> {
            boolean longEnough = s.optBoolean("live") || s.optDouble("length") > 20;
            boolean videoPage = s.optBoolean("page") && s.optDouble("wide") > 0.45;
            if ((autoFullDone && !picked) || overlays.any() || browser.isVideoMode()) return;
            if (!s.optBoolean("found")) {
                // The player sits in a frame from another website that hasn't answered (yet): such
                // frames can take several seconds to load. If it never answers, enlarge the whole frame.
                if (!s.optBoolean("frame") || !(s.optBoolean("page") || picked) || deadAt > lastClick) return;
                if (silentSince == 0) silentSince = now;
                if (now - silentSince >= 7500) goFullAuto(true);
                return;
            }
            if (!s.optBoolean("playing")) {
                if (!videoPage && !longEnough) return;
                // The viewer picked this video, but the site waits for another click: start it.
                // (Not after a click on the video itself: that click was the play button.)
                // (It may wait where the viewer left off: Miruro goes there by itself, 0:44, and stops.)
                // Again a few seconds later if it still waits: a player that wasn't ready yet ignores the first one (Miruro's).
                if (videoPage && !ranHere && !picked && startTries < 3 && now - startedAt > 3500) {
                    startTries++;
                    startedAt = now;
                    browser.video("start", 0, null);
                }
                return;
            }
            ranHere = true;
            if (!longEnough && !picked) return;    // a short clip nobody clicked is usually decoration
            boolean loud = !s.optBoolean("muted") && s.optDouble("area") > 0.25;
            // Started just after a click (10 s), or after the app moved on to the next episode (30 s): asked for,
            // even when the site starts it muted (the Apple TV's rule since 1.9.1: a player can remember a mute).
            long since = SystemClock.uptimeMillis();
            boolean asked = s.optDouble("area") > 0.25 && (since - lastClick < 10000 || carrying(since));
            if (loud || videoPage || picked || asked) goFullAuto(true);
        });
    }

    private void goFullAuto(boolean unmute) {
        autoFullDone = true;
        autoFullAt = SystemClock.uptimeMillis();
        fullScreenVideo(true);
        if (!unmute) return;
        // The viewer picked this video: give it sound. Players often start a moment later, or
        // muted by themselves, so look a few more times (only in the first 20 seconds).
        int page = soundPage = soundPage + 1;
        for (int d : new int[]{0, 1500, 3500, 6000, 10000, 15000, 20000}) {
            handler.postDelayed(() -> {
                if (page != soundPage || !browsing) return;
                browser.video("state", 0, st -> {
                    if (page != soundPage || !st.optBoolean("found") || !st.optBoolean("playing")) return;
                    soundPage++;                        // done: never fight a viewer who mutes it later
                    if (st.optBoolean("muted")) browser.video("sound", 0, null);
                });
            }, d);
        }
    }

    /** How far the video got, for Continue watching (only pages already in the row: watched full screen). */
    private void saveProgress(JSONObject s) {
        if (!browsing || !s.optBoolean("found") || s.optBoolean("live") || s.optDouble("length", 0) <= 0 || tvPlayerShown() != null) return;
        watched.progress(browser.url(), s.optDouble("time", 0), s.optDouble("length", 0));
    }

    /** Play on a page (the remote's Play, "Hey Google, play") after leaving full screen: full screen again. */
    private void playFull() {
        browser.video("play", 0, s -> {
            if (s.optBoolean("found") && browsing && !browser.isVideoMode() && store.on("autofull", true)) goFullAuto(false);
        });
    }

    private void pagePlayPause() {
        browser.video("state", 0, s -> {
            if (!s.optBoolean("found")) return;
            if (s.optBoolean("playing")) browser.video("pause", 0, null);
            else playFull();
        });
    }

    /** This page's video was watched before (the TV went off halfway): carry on from there. */
    private void resumeIfWatchedBefore(int tries) {
        // Keyed by the address too: kisskh moves to another episode or show without a new page, and there an episode
        // watched halfway before must carry on as well (the Apple TV's 1.9.8: forget the last page's things on a move).
        String page = browser.pageNumber() + " " + browser.url().replaceFirst("#.*", "");
        if (resumedPage.equals(page) || !browsing) return;
        browser.video("state", 0, s -> {
            if (!browsing || !page.equals(browser.pageNumber() + " " + browser.url().replaceFirst("#.*", ""))) return;
            double length = s.optDouble("length", 0), now = s.optDouble("time", 0);
            if (!s.optBoolean("found") || length <= 0) {        // its length may not be known yet
                if (tries < 3) handler.postDelayed(() -> resumeIfWatchedBefore(tries + 1), 1500);
                return;
            }
            resumedPage = page;
            if (s.optBoolean("live")) return;
            double at = watched.resumeTime(browser.url(), length);
            if (at < 0 || at < now + 30) return;
            browser.video("seek", (int) (at - now), st -> {
                if (browser.isVideoMode()) hud.show(0, "Continuing from " + clock(at), st, 4000);
                else toaster.note("Continuing from " + clock(at));
            });
        });
    }

    private static String clock(double seconds) {
        int s = (int) seconds, h = s / 3600, m = (s % 3600) / 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, s % 60);
    }

    /** Every second while a video fills the TV: near the end of an episode, the Next episode button. */
    private final Runnable nextCheck = new Runnable() {
        @Override
        public void run() {
            if (!browsing || !browser.isVideoMode()) {
                showNext(false);
                return;
            }
            handler.postDelayed(this, 1000);
            if (!looksLikeAnEpisode()) return;
            browser.video("state", 0, s -> {
                double length = s.optDouble("length", 0), left = length - s.optDouble("time", 0);
                boolean wanted = s.optBoolean("found") && !s.optBoolean("live") && length > 300 && left < 45 && left > 2
                        && !browser.url().equals(nextDismissed) && browser.isVideoMode() && !overlays.any();
                if (wanted != nextShown) showNext(wanted);
            });
        }
    };

    /** An episode of a show: FlixTor's "/watch/tv/...", "season", "episode", "S01E02". */
    private boolean looksLikeAnEpisode() {
        String text = browser.url() + " " + browser.title();
        return java.util.regex.Pattern.compile("episode|season|/tv/|\\bs\\d{1,2} ?e\\d{1,3}\\b", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(text).find();
    }

    private void showNext(boolean show) {
        nextShown = show;
        if (show) {
            android.text.SpannableString t = new android.text.SpannableString("\u25b6  Next episode\nOK plays it  \u00b7  Back hides this");
            int cut = t.toString().indexOf('\n');
            t.setSpan(new android.text.style.RelativeSizeSpan(0.62f), cut, t.length(), 0);
            nextChip.setText(t);
            nextChip.setAlpha(0);
            nextChip.setVisibility(View.VISIBLE);
            nextChip.animate().alpha(1).setDuration(200).start();
        } else {
            nextChip.setVisibility(View.GONE);
        }
    }

    /**
     * Straight on to the next episode: the site's own Next button (kisskh's; its player uses it at the end only
     * when the site's "auto next" is on), else the page's player to its end, and the site plays the next one
     * (FlixTor).
     */
    private void nextEpisode() {
        showNext(false);
        nextDismissed = browser.url();
        // As if picked: the next episode fills the TV when it plays. Before the click: kisskh changes its address
        // at once, and that's when the app starts looking for the new video.
        lastClick = SystemClock.uptimeMillis();
        nextAt = lastClick;
        browser.siteNext(clicked -> {
            if (clicked) {
                autoFullDone = false;
                watchForVideo(1500);
                browser.video("state", 0, s -> {
                    if (browser.isVideoMode()) hud.show(0, "Next episode\u2026", s, 2500);
                });
                return;
            }
            browser.video("seek", 1_000_000_000, s -> {
                browser.video("play", 0, null);
                if (browser.isVideoMode()) hud.show(0, "Next episode\u2026", s, 2500);
            });
            // Still here at the end? Its button may only have been away for a moment (kisskh draws it anew at times).
            handler.postDelayed(() -> {
                if (!browsing || overlays.any() || !browser.url().equals(nextDismissed)) return;
                nextAt = SystemClock.uptimeMillis();
                browser.siteNext(late -> {
                    if (!late) return;
                    autoFullDone = false;
                    watchForVideo(1500);
                });
            }, 4000);
        });
    }

    /** Once a page has loaded: how many ads were blocked on it, quietly in the corner. */
    private void noteBlocked() {
        if (!browsing || browser.isVideoMode() || overlays.any()) return;
        int page = browser.pageNumber(), n = browser.blockedOnPage();
        if (page == notedBlockedPage || n <= 0) return;
        notedBlockedPage = page;
        toaster.note(n == 1 ? "1 ad blocked" : n + " ads blocked");
    }

    /** Keeps the screen saver away while something is playing. */
    private void watchVideo() {
        if (isFinishing()) return;
        refreshMedia();
        root.postDelayed(this::watchVideo, browsing ? 10000 : 15000);
    }

    /** Tells the TV's media controls what is playing (also a moment after each command). */
    private void refreshMedia() {
        TvPlayer t = tvPlayerShown();
        if (t != null) {
            root.setKeepScreenOn(false);                          // the TV player keeps the screen on while it plays
            JSONObject st = t.mediaState();
            mediaState(st);
            checkStillWatching(st.optBoolean("playing"), t);
        } else if (browsing) {
            browser.video("state", 0, st -> {
                // No screen saver during a video, but a paused one lets it come (a still picture left for hours marks
                // an OLED screen). A video the app can't see into, filling the screen: kept on, to be safe.
                root.setKeepScreenOn(st.optBoolean("found") ? st.optBoolean("playing") : browser.isFullscreen());
                mediaState(st);
                checkStuck(st);
                checkStillWatching(st.optBoolean("found") && st.optBoolean("playing"), null);
            });
        } else {
            media.clear();
        }
    }

    private void mediaState(JSONObject s) {
        sawVideo(s);
        if (s.optBoolean("found")) videoLive = s.optBoolean("live") || s.optDouble("length", 0) <= 0;
        // The speed the video really plays at: the next show's video (kisskh, without a new page) starts at normal.
        if (s.optBoolean("found") && s.has("rate")) speed = (int) Math.round(s.optDouble("rate", 1) * 100);
        lastLive = s.optBoolean("found") && s.optBoolean("live");
        lastPlaying = s.optBoolean("playing");
        saveProgress(s);
        if (s.optBoolean("found") && s.optBoolean("playing")) dropStill();
        keepFrame(s);
        if (s.optBoolean("playing")) hud.playing();      // played again some other way: no "paused" left showing
        media.update(s.optBoolean("found"), s.optBoolean("playing"), s.optDouble("time", 0), s.optDouble("length", 0),
                s.optBoolean("live"), Hosts.name(browser.title(), browser.host(), browser.url()), Hosts.plain(browser.host()));
    }

    /** Hours without a button press while a video plays: pause it and ask (OK carries on). */
    private void checkStillWatching(boolean playing, TvPlayer t) {
        long now = SystemClock.uptimeMillis();
        if (!playing || !store.on("stillWatching", true) || now - lastActive < STILL_WATCHING_MS) return;
        lastActive = now - STILL_WATCHING_MS + 600_000;           // if it didn't pause, look again in 10 minutes
        android.util.Log.i("KBrowser", "no button for 3 hours: paused, still watching?");
        if (t != null) {
            t.askStillWatching();
            return;
        }
        browser.video("pause", 0, s -> {
            if (browser.isVideoMode()) hud.show(R.drawable.ic_pause, "Still watching? Press OK", s, 0);
            else toaster.show("Paused after 3 hours. Still watching?", 8000);
            refreshMediaSoon.run();
        });
    }

    private TvPlayer tvPlayerShown() {
        Overlay top = overlays.any() ? overlays.top() : null;
        return top instanceof TvPlayer ? (TvPlayer) top : null;
    }

    /** Commands from Google Assistant and the TV's media controls. */
    private final class MediaCommands implements MediaControls.Player {
        @Override
        public void play() {
            lastActive = SystemClock.uptimeMillis();           // a voice command: someone's there
            TvPlayer t = tvPlayerShown();
            if (t != null) t.play();
            else if (browsing && !browser.isVideoMode()) playFull();
            else if (browsing) videoCommand("play", 0, R.drawable.ic_play_arrow, "");
            handler.removeCallbacks(refreshMediaSoon);
            handler.postDelayed(refreshMediaSoon, 700);
        }

        @Override
        public void pause() {
            lastActive = SystemClock.uptimeMillis();           // a voice command: someone's there
            TvPlayer t = tvPlayerShown();
            if (t != null) t.pause();
            else if (browsing) browser.video("pause", 0, st -> {
                if (st.optBoolean("found") && browser.isVideoMode() && !st.optBoolean("playing")) hud.paused(st);
            });
            handler.removeCallbacks(refreshMediaSoon);
            handler.postDelayed(refreshMediaSoon, 700);
        }

        @Override
        public void skip(int seconds) {
            if (seconds == 0) return;
            lastActive = SystemClock.uptimeMillis();
            TvPlayer t = tvPlayerShown();
            if (t != null) t.skip(seconds);
            else if (browsing) videoCommand("seek", seconds, seconds < 0 ? R.drawable.ic_replay_10 : R.drawable.ic_forward_10,
                    Skips.label(seconds));
            handler.removeCallbacks(refreshMediaSoon);
            handler.postDelayed(refreshMediaSoon, 700);
        }
    }


    private void afterClick() {
        watchForVideo(900);
        clickLooks = 2;
        follow(CLICKED_LOOKS, SystemClock.uptimeMillis());
        handler.postDelayed(this::checkSignIn, 900);
        handler.postDelayed(browser::collectGuard, 450);
        handler.postDelayed(browser::collectGuard, 1600);
    }

    // ------------------------------------------------------------ what pages report

    /**
     * The page moved on while a video filled the TV, or just after it stopped by itself (an episode ended and the
     * site went on to the next one, FlixTor's way, or kisskh's own "auto next"): the next video there is asked for too
     * and fills the TV (the Apple TV's rule since 1.2 and 1.9.1). Not after the viewer left full screen or took the menu.
     */
    /** Within 30 s of moving on to a next video (carryOnIfWatching, nextEpisode), unless the viewer left full screen since. */
    private boolean carrying(long now) {
        return now - nextAt < 30000 && nextAt > viewerLeftFullAt;
    }

    private void carryOnIfWatching() {
        long now = SystemClock.uptimeMillis();
        boolean pageEndedIt = fullEndedAt > 0 && now - fullEndedAt < 20000 && fullEndedAt - viewerLeftFullAt > 3000;
        if (browser.isVideoMode() || pageEndedIt) nextAt = now;
    }

    /**
     * A page video that played, then stopped moving while not paused (a frozen live stream, a server that stopped
     * answering): after about 20 s a nudge (back to "now" for a live one, a second back otherwise); still stuck, the
     * page again, which carries on there. Twice per page at most. (The Apple TV's 1.5, for its own player.)
     */
    private void checkStuck(JSONObject s) {
        long now = SystemClock.uptimeMillis();
        String url = browser.url();
        if (!url.equals(stuckUrl)) {
            stuckUrl = url;
            stuckTries = 0;
            playedHere = false;
            saidWaiting = false;
            stuckTime = -1;
        }
        if (!s.optBoolean("found") || !s.optBoolean("playing")) {
            stuckTime = -1;
            return;
        }
        double t = s.optDouble("time", 0);
        if (stuckTime < 0 || Math.abs(t - stuckTime) > 0.3) {
            if (stuckTime >= 0 && t > stuckTime) playedHere = true;
            stuckTime = t;
            stuckSince = now;
            return;
        }
        if (now - stuckSince < 20000) return;
        if (!playedHere) {                                   // slow to start, or not on yet: left alone, but not a black screen without a word
            if (!saidWaiting && browser.isVideoMode()) toaster.show("Still waiting for the stream\u2026 Back leaves full screen.", 7000);
            saidWaiting = true;
            return;
        }
        stuckSince = now;
        if (stuckTries >= 2) return;
        stuckTries++;
        android.util.Log.i("KBrowser", "video stuck at " + (int) t + " s, try " + stuckTries);
        toaster.show("The video froze. Trying again\u2026", 3500);
        if (stuckTries == 1) {
            boolean live = s.optBoolean("live") || s.optDouble("length", 0) <= 0;
            browser.video(live ? "live" : "seek", live ? 0 : -1, null);
        } else {
            nextAt = now;                                    // the page again: its video fills the TV again
            if (browser.isVideoMode()) fullEndedAt = 0;
            browser.reload();
        }
    }

    private final class PageEvents implements Browser.Listener {
        @Override
        public void onPageStarted(String url) {
            skips.cancel();                           // a jump gathered on the last page isn't for this one
            seenVideo = null;
            carryOnIfWatching();
            hideRing(false);
            layerOpen = false;
            clickLooks = 0;
            pagePath = url == null ? null : Uri.parse(url).getPath();
            newStart(START_LOOKS[0]);
            presses++;                              // (an arrow's second look isn't for this page)
            speed = 100;                            // a new page plays at normal speed
            videoLive = true;
            autoFullDone = false;
            startTries = 0;
            startedAt = 0;
            ranHere = false;
            silentSince = 0;
            soundPage++;                            // a new page: forget the last one's sound checks
            toldAboutTvPlayer = false;
            if (leaveSheet != null) leaveSheet.close();   // a question about the page before this one
            loading.progress(5);
        }

        @Override
        public void onPageVisible() {
            if (wentBack) backWhereItWas();
            if (paintedAt == 0) paintedAt = SystemClock.uptimeMillis();
            uncover();
        }

        @Override
        public void onPageFinished(String url) {
            if (paintedAt == 0) paintedAt = SystemClock.uptimeMillis();
            uncover();
            if (notLoading != null) browser.drawn(yes -> {
                if (yes && notLoading != null) notLoading.closeQuietly();          // it came after all
            });
            if (wentBack) backWhereItWas();
            loading.progress(100);
            watchForVideo(800);
            handler.postDelayed(MainActivity.this::checkSignIn, 300);
            handler.postDelayed(MainActivity.this::checkSignIn, 1800);
            handler.postDelayed(MainActivity.this::checkSignIn, 4500);
            handler.removeCallbacks(autoCheck);
            handler.postDelayed(autoCheck, 1500);
            handler.postDelayed(MainActivity.this::noteBlocked, 2500);
            checkTileMoved(url);
        }

        @Override
        public void onAddressChanged(String url) {
            carryOnIfWatching();
            layerOpen = false;
            clickLooks = 0;
            // The page changed itself. Another page of the site: begin there. The same one, shown another way (a filter):
            // the outline stays on what was clicked, if that's still there.
            String path = Uri.parse(url).getPath();
            boolean was = ring.isOn() && java.util.Objects.equals(path, pagePath);
            pagePath = path;
            hideRing(false);
            handler.removeCallbacks(startLook);
            int mine = presses;
            handler.postDelayed(() -> {
                if (!browsing || mine != presses || ring.isOn()) return;
                if (wentBack) {                         // Back, on a site that shows its pages without loading them (PPV)
                    backWhereItWas();
                    return;
                }
                browser.jumped(j -> {
                    if (!onPage() || mine != presses || ring.isOn()) return;
                    if (was && j.has("l")) landOn(j);
                    else newStart(200);
                });
            }, 700);
            // A new video may be on its way, and the viewer may have just picked it.
            autoFullDone = false;
            startTries = 0;
            startedAt = 0;
            ranHere = false;
            silentSince = 0;
            watchForVideo(800);
            handler.removeCallbacks(autoCheck);
            handler.postDelayed(autoCheck, 1500);
        }

        @Override
        public void onProgress(int percent) {
            loading.progress(percent);
        }

        @Override
        public void onPageCrashed(String url, boolean crashed) {
            // TVs with little memory close a busy page's engine, often while KTV is behind another app. Open the
            // page again once, rather than leaving the viewer on My Websites. Not on a small box (by choice): it goes
            // to My Websites, where Continue watching still carries on with one click.
            long now = SystemClock.uptimeMillis();
            String host = url == null ? null : Uri.parse(url).getHost();
            boolean forMemory = !crashed && host != null && url.startsWith("http");
            boolean again = forMemory && !Device.small && (lastReopened == 0 || now - lastReopened > 120000);
            goHome();
            if (forMemory && Device.small) {
                if (leftAt != 0) closedWhileAway = Hosts.plain(host);            // said when the viewer is back
                else toaster.show(Hosts.plain(host) + " was closed to free up memory.", 4500);
                return;
            }
            if (!again) {
                toaster.show("The website stopped working. Open it again to continue.", 5000);
                return;
            }
            lastReopened = now;
            if (leftAt != 0) {                         // behind another app: when the viewer comes back, not now
                reopenWhenBack = url;
                return;
            }
            open(url, Hosts.plain(host));
            toaster.show(Hosts.plain(host) + " was closed to free up memory. Opening it again\u2026", 4500);
        }

        @Override
        public void onFullscreenChanged() {
            if (pointer != null) videoModeChanged();
        }

        @Override
        public void onError(String url, String reason, boolean secure, boolean network) {
            // Offline (often a TV that has just woken up and is joining the Wi-Fi again): every address would fail
            // the same way, so no other addresses; the page opens by itself once the TV is back on the internet.
            boolean offline = network && !Online.now(MainActivity.this);
            if (!offline && tryOtherAddress(url)) return;
            if (!browsing || overlays.any()) return;
            dropStill();
            loading.hideCover();
            String host = Uri.parse(url).getHost();
            String name = host == null ? "this page" : host;
            Sheet s = new Sheet(MainActivity.this, Ui.icon(MainActivity.this, R.drawable.ic_wifi_off, getColor(R.color.focus)),
                    offline ? "The TV is offline" : "Can't open " + name,
                    offline ? "There's no internet connection. " + Hosts.plain(name) + " will open when it's back." : reason);
            if (offline) {
                Runnable stop = Online.whenBack(MainActivity.this, () -> {
                    if (s.stack == null || !browsing) return;
                    android.util.Log.i("KBrowser", "back online: opening " + name);
                    s.closeQuietly();
                    browser.load(url);
                });
                s.whenClosed(stop);
            }
            s.choice(R.drawable.ic_refresh, "Try again", () -> browser.load(url));
            if (secure && !offline) s.choice(R.drawable.ic_language, "Try a less secure connection", () -> browser.load("http" + url.substring(5)));
            s.choice(R.drawable.ic_home, "My Websites", MainActivity.this::goHome);
            s.ifDismissed(() -> {
                if (browsing && !browser.goBack()) goHome();
            });
            overlays.show(s);
        }

        /** The page's player isn't there (a game that's over): said in plain words, instead of filling the TV with "404 Not Found". */
        @Override
        public void onDeadPlayer(boolean live) {
            deadAt = SystemClock.uptimeMillis();
            silentSince = 0;
            if (browser.isVideoMode() || overlays.any()) return;
            toaster.show(live ? "This stream isn't available right now. Try another link or another game."
                    : "This video isn't available right now. Try again later.", 6000);
        }

        @Override
        public void onBlocked(String message, boolean needsViewer) {
            if (needsViewer) {
                toaster.show(message, 3500);
                return;
            }
            if (browser.isVideoMode()) return;            // nothing over a video that fills the screen
            if (!toldAboutTvPlayer && browser.popupsBlocked() >= 3 && browser.stream() != null) {
                toldAboutTvPlayer = true;
                toaster.show("Lots of ads here. To see only the video, open the menu, then More > Watch in the TV player.", 5500);
                return;
            }
            toaster.note(message);                        // a quiet shield in the corner
        }

        /** The click was eaten by a hidden layer that is gone now: click once more for the viewer. */
        @Override
        public void onClickAgain() {
            if (!browsing || overlays.any() || browser.isVideoMode() || ++clicksAgain > 3) return;
            pointer.tapAt(pointer.x() / Math.max(1, root.getWidth()), pointer.y() / Math.max(1, root.getHeight()));
            handler.postDelayed(browser::collectGuard, 450);
        }

        @Override
        public void onFakePage() {
            if (overlays.any()) return;
            overlays.show(new Sheet(MainActivity.this, Ui.icon(MainActivity.this, R.drawable.ic_shield, getColor(R.color.focus)),
                    "This looks like a fake check", "Pages that ask you to click \"Allow\" usually want to send you ads. Real checks never need that.")
                    .choice(R.drawable.ic_arrow_back, "Go back", () -> {
                        if (!browser.goBack()) goHome();
                    })
                    .choice(R.drawable.ic_close, "Stay anyway", () -> {}));
        }

        @Override
        public void onLeftSite(String from, String to) {
            if (!noticed.add(Hosts.site(from) + " " + Hosts.site(to))) return;      // say it once
            toaster.show("Now on " + Hosts.plain(to) + ". Press Back to return to " + Hosts.plain(from) + ".", 4500);
        }

        @Override
        public void onAskRedirect(String to, Runnable go) {
            if (overlays.any()) return;
            leaveSheet = new Sheet(MainActivity.this, Ui.icon(MainActivity.this, R.drawable.ic_shield, getColor(R.color.focus)),
                    "Leave this website?", "This page wants to send you to " + Hosts.plain(to)
                    + ". Ads often do this. If you didn't expect it, stay here.")
                    .choice(R.drawable.ic_close, "Stay here", () -> {})
                    .choice(R.drawable.ic_open_in_new, "Go there", () -> {
                        lastClick = SystemClock.uptimeMillis();   // the viewer chose it: a video there may fill the screen
                        go.run();
                    });
            overlays.show(leaveSheet);
        }

        @Override
        public void onIcon(String host, Bitmap icon) {
            if (isSaved(host)) icons.offer(host, icon);
        }

        @Override
        public void onIconUrl(String host, String url) {
            if (isSaved(host)) icons.offer(host, url);
        }

        @Override
        public void onPageDialog(int kind, String text, String value, Consumer<String> answer) {
            if (kind == 2) {
                overlays.show(new Entry(MainActivity.this, Entry.TEXT, "The website asks", text, "", value == null ? "" : value,
                        "OK", null, answer).ifCancelled(() -> answer.accept(null)));
                return;
            }
            Sheet s = new Sheet(MainActivity.this, null, browser.host(), text);
            s.choice(R.drawable.ic_check, "OK", () -> answer.accept(""));
            if (kind == 1) s.choice(R.drawable.ic_close, "Cancel", () -> answer.accept(null));
            s.ifDismissed(() -> answer.accept(null));
            overlays.show(s);
        }
    }

    /** The bar's "Remove from My Websites": one of the usual sites is hidden (Settings brings it back), another removed. */
    private void removeThisSite(String host) {
        for (Site s : new java.util.ArrayList<>(store.sites)) {
            if (!s.host().equals(host)) continue;
            store.sites.remove(s);
            if (s.id != null) store.hide(s.id);
            saveAndShow(0);
            toaster.show(s.id != null ? s.name + " is hidden. Settings, Hidden websites, brings it back."
                    : "Removed " + s.name + " from My Websites.", 3500);
            return;
        }
    }

    /**
     * The bar's Search (the Apple TV's): the site's own search box, clicked, so the TV's keyboard comes up for it; or
     * the button that opens one, clicked, then its box once it shows. With neither: the web search.
     */
    private void searchSite() {
        browser.findSearch(r -> {
            if (!browsing || overlays.any()) return;
            if (!r.has("l")) {
                toaster.show("This page has no search box. You can search the web instead.", 3500);
                showSearch();
                return;
            }
            clickOn(r);
            if (!"button".equals(r.optString("kind"))) return;
            handler.postDelayed(() -> browser.findSearch(box -> {       // the box it opened (FlixTor's slides open)
                if (browsing && !overlays.any() && "box".equals(box.optString("kind"))) clickOn(box);
            }), 900);
        });
    }

    /** Puts the pointer on something the page reported (0..1 of the screen) and clicks it, as OK does. */
    private void clickOn(JSONObject r) {
        float w = root.getWidth(), h = root.getHeight();
        hideRing(true);
        pointer.moveTo((float) (r.optDouble("l") + r.optDouble("w") / 2) * w, (float) (r.optDouble("t") + r.optDouble("h") / 2) * h);
        lastClick = SystemClock.uptimeMillis();
        browser.beforeClick(pointer.x(), pointer.y());
        pointer.touchDown();
        handler.postDelayed(() -> {
            pointer.touchUp();
            afterClick();
        }, 80);
    }

    private boolean isSaved(String host) {
        for (Site s : store.sites) if (s.host().equals(host)) return true;
        return false;
    }

    // ------------------------------------------------------------ browser bar

    private void showBar() {
        if (overlays.any() || !browsing) return;
        if (browser.isVideoMode()) viewerLeftFullAt = SystemClock.uptimeMillis();   // the viewer takes over
        String host = browser.host();
        boolean video = browser.isVideoMode();
        String title = Hosts.name(browser.title(), host, browser.url());
        // A usual site's front page: its name (its title is for search engines: "Get Every streams").
        SiteList.Usual usual = store.usual.of(host);
        String path = Uri.parse(String.valueOf(browser.url())).getPath();
        if (usual != null && (path == null || path.length() <= 1)) title = usual.name;
        Bar bar = new Bar(this, HomeScreen.picture(this, icons.get(host), title, 0xFF8A6FA8, 28), title, Hosts.plain(host), this::showSearch);
        // My Websites first, with the focus on it: getting back to the start is what the menu is most often for.
        bar.button(R.drawable.ic_home, "My Websites", true, false, this::goHome).startHere();
        if (video) {
            bar.button(R.drawable.ic_fullscreen_exit, "Exit full screen", true, false, () -> {
                if (!browser.exitFullscreen() && browser.isFilled()) browser.video("unfill", 0, null);
            }).startHere();                     // during a video, leaving full screen is the likely wish
            if (!videoLive) bar.button(R.drawable.ic_speed, speedLabel(), "Speed", true, true, () -> changeSpeed(bar));
            if (browser.isFullscreen()) bar.button(R.drawable.ic_tune, "Site controls", "Show the website's own controls", true, false, this::showSiteButtons);
        } else {
            bar.button(R.drawable.ic_arrow_back, "Back", browser.canGoBack(), false, this::pageBack);
            bar.button(R.drawable.ic_search, "Search", "Search this website", true, false, this::searchSite);
        }
        bar.button(R.drawable.ic_refresh, "Reload", true, false, browser::reload);
        if (!video) {
            bar.button(R.drawable.ic_fullscreen, "Full screen", "Full-screen video", true, false, this::fullScreenVideo);
            if (!isSaved(host)) bar.button(R.drawable.ic_bookmark_add, "Save", "Add to My Websites", true, false, this::addThisPage);
        }
        bar.button(R.drawable.ic_settings, "More", true, false, this::showPageOptions);
        overlays.show(bar);
    }

    private static final int[] SPEEDS = {100, 125, 150, 200, 75};     // percent; each press takes the next

    private void changeSpeed(Bar bar) {
        int i = 0;
        for (int k = 0; k < SPEEDS.length; k++) if (SPEEDS[k] == speed) i = k;
        speed = SPEEDS[(i + 1) % SPEEDS.length];
        browser.video("rate", speed, null);
        bar.label(speedLabel());
    }

    private String speedLabel() {
        return "Speed: " + speedText(speed);
    }

    private static String speedText(int percent) {
        return percent == 100 ? "normal" : (percent / 100.0 + "\u00d7").replace(".0\u00d7", "\u00d7");
    }

    private void addThisPage() {
        String url = browser.url(), host = browser.host();
        if (Site.cleanAddress(url) == null) return;
        String base = Uri.parse(url).getScheme() + "://" + host + "/";
        String title = browser.title();
        String name = title.length() <= 24 ? title : Hosts.plain(host);
        SiteList.Usual usual = store.usual.of(host);
        if (usual != null && store.find(usual.id) != null) {
            toaster.show(store.find(usual.id).name + " is already on My Websites.", 3000);
            return;
        }
        if (usual != null) {
            name = usual.name;
            store.unhide(usual.id);
        }
        store.sites.add(new Site(name, base, usual == null ? null : usual.id, usual == null ? null : usual.address));
        store.save();
        home.show(store.sites, store.sites.size() - 1);
        icons.fetch(base, host);
        toaster.show("Added " + name + " to My Websites.", 3000);
    }

    private void showPageOptions() {
        String host = browser.host(), site = Hosts.site(host);
        Sheet sheet = new Sheet(this, HomeScreen.picture(this, icons.get(host), host, 0xFF8A6FA8, 48), Hosts.plain(host), "Only for this website")
                .setting(R.drawable.ic_zoom_in, "Page size", () -> store.zoom(host) + "%", () -> {
                    int z = store.zoom(host);
                    store.set("zoom:" + site, z >= 200 ? 75 : z + 25);
                    browser.applyZoom();
                })
                .choice(R.drawable.ic_live_tv, "Watch in the TV player", this::tvPlayer)
                .more(R.drawable.ic_key, "Saved sign-ins", this::showSignIns)
                .choice(R.drawable.ic_ink_eraser, "Hide part of the page", this::startZap);
        if (!store.removed(host).isEmpty()) sheet.choice(R.drawable.ic_undo, "Show hidden parts again", () -> {
            store.clearRemoved(host);
            browser.reload();
        });
        if (browser.canGoForward()) sheet.choice(R.drawable.ic_arrow_forward, "Forward again", browser::goForward);
        sheet.setting(R.drawable.ic_shield, "Block ads and pop-ups", () -> store.on("block:" + site, true) ? "On" : "Off", () -> {
                    store.set("block:" + site, !store.on("block:" + site, true));
                    browser.reload();
                })
                .setting(R.drawable.ic_desktop_windows, "Computer version", () -> store.desktop(host) ? "On" : "Off", () -> {
                    store.set("desktop:" + site, !store.desktop(host));
                    browser.reload();
                })
                .more(R.drawable.ic_settings, "All settings", this::showSettings);
        // Asked first: one press on the bar used to do it.
        if (isSaved(host)) sheet.danger(R.drawable.ic_bookmark_remove, "Remove from My Websites", () -> overlays.show(
                new Sheet(this, HomeScreen.picture(this, icons.get(host), host, 0xFF8A6FA8, 48), "Remove from My Websites?", Hosts.plain(host))
                        .choice(R.drawable.ic_close, "Keep it", () -> {})
                        .danger(R.drawable.ic_bookmark_remove, "Remove", () -> removeThisSite(host))));
        overlays.show(sheet);
    }

    private void showSearch() {
        Entry e = new Entry(this, Entry.SEARCH, "Search or go to a website", "Type what you're looking for, or a web address. Press Back to close the keyboard.",
                "Search or web address", "", "Go", t -> t.isEmpty() ? "Type something first." : null,
                t -> open(Site.addressOrSearch(t, store.searchUrl()), t));
        for (String end : new String[]{".com", ".org", ".net"}) e.chip(end, () -> e.setText(e.text() + end));
        if (browsing) e.chip("Edit this address", () -> e.setText(browser.url()));
        overlays.show(e);
    }

    // ------------------------------------------------------------ saved sign-ins

    private Vault.Login pendingLogin;       // typed on the page, not saved yet
    private final Runnable signInCheck = this::checkSignIn;   // one object, so a repeat can be cancelled

    /** Remembers the user name and password currently typed on the page. */
    private void noteTypedSignIn() {
        String host = browser.host();
        browser.signIn("look", host, "", "", look -> note(look, host));
    }

    private boolean note(JSONObject look, String host) {
        String pass = look.optString("pass");
        if (pass.length() < 3 || !look.optBoolean("https") || !host.equals(look.optString("host"))) return false;
        pendingLogin = new Vault.Login(Hosts.plain(host), look.optString("user"), pass);
        return true;
    }

    /** Fills in a saved sign-in, remembers what is being typed, and offers to save it. */
    private void checkSignIn() {
        if (!browsing || overlays.any()) return;
        String host = browser.host();
        if (host.isEmpty()) return;
        browser.signIn("look", host, "", "", look -> {
            if (!browsing || !host.equals(look.optString("host")) || !look.optBoolean("https")) return;
            boolean form = look.optBoolean("form"), userOnly = look.optBoolean("userOnly");
            List<Vault.Login> saved = vault.forHost(host);
            if (note(look, host)) {
                // still typing
            } else if (form || userOnly) {
                if (form) pendingLogin = null;      // the form is (back) and empty: not signed in
                Vault.Login auto = vault.automatic(host);
                boolean byItself = form && auto != null && (autoGoing(host) ? !autoSubmitted : autoWanted(host));
                if (auto != null && form) autoLog("sign-in form found" + (byItself ? "" : ", not sending (" + (autoSubmitted ? "already sent" : "resting") + ")"));
                if (byItself) autoSubmit(auto, host);
                else if (!saved.isEmpty()) fill(saved.get(0), host);
            } else if (pendingLogin != null && Hosts.sameSite(host, pendingLogin.host)) {
                offerToSave(pendingLogin);          // the sign-in box is gone: it probably worked
                pendingLogin = null;
            }
            // Keep watching while something is being typed, so Enter on the TV keyboard is noticed too.
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if ((form || userOnly) && keyboard != null && keyboard.isAcceptingText()) {
                handler.removeCallbacks(signInCheck);
                handler.postDelayed(signInCheck, 500);
            }
        });
    }

    private void fill(Vault.Login login, String host) {
        browser.signIn("fill", host, login.user, login.pass, r -> {
            if (r.optBoolean("filled")) toaster.show("Filled in your sign-in" + (login.user.isEmpty() ? "." : " for " + login.user + "."), 3000);
        });
    }

    private void offerToSave(Vault.Login typed) {
        if (vault.isNever(typed.host)) return;
        boolean update = false;
        for (Vault.Login l : vault.forHost(typed.host)) {
            if (!l.user.equals(typed.user)) continue;
            if (l.pass.equals(typed.pass)) return;          // already saved
            update = true;
        }
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_key, getColor(R.color.focus)),
                update ? "Update the password?" : "Save this sign-in?",
                typed.host + (typed.user.isEmpty() ? "" : "\n" + typed.user)
                        + "\n\nIt is kept encrypted on this TV and filled in next time. Anyone using this TV could then sign in.")
                .choice(R.drawable.ic_check, update ? "Update" : "Save", () -> {
                    boolean ok = vault.save(typed.host, typed.user, typed.pass);
                    toaster.show(ok ? "Saved." : "It couldn't be saved on this TV.", 2500);
                })
                .choice(R.drawable.ic_key, update ? "Update and sign in automatically" : "Save and sign in automatically", () -> {
                    boolean ok = vault.save(typed.host, typed.user, typed.pass, true);
                    toaster.show(ok ? "Saved. When " + typed.host + " signs you out, KTV will sign you back in." : "It couldn't be saved on this TV.", 4500);
                })
                .choice(R.drawable.ic_close, "Not now", () -> {})
                .choice(R.drawable.ic_visibility_off, "Never for this website", () -> vault.setNever(typed.host)));
    }

    private void showSignIns() {
        String host = browser.host();
        Sheet s = new Sheet(this, Ui.icon(this, R.drawable.ic_key, getColor(R.color.focus)), "Saved sign-ins", Hosts.plain(host));
        for (Vault.Login l : vault.forHost(host)) {
            s.choice(R.drawable.ic_person, "Use " + (l.user.isEmpty() ? "saved password" : l.user), () -> fill(l, host));
        }
        s.choice(R.drawable.ic_add, "Add a sign-in", () -> editSignIn(Hosts.plain(host), "", true, () -> {
            List<Vault.Login> l = vault.forHost(host);
            if (!l.isEmpty() && browsing) fill(l.get(0), host);
        }));
        s.more(R.drawable.ic_lock, "Manage all", this::manageSignIns);
        overlays.show(s);
    }

    private void editSignIn(String host, String user, boolean askAuto, Runnable saved) {
        overlays.show(new Entry(this, Entry.USER, "User name or email", "For " + host, "name@example.com", user, "Next", null,
                u -> overlays.show(new Entry(this, Entry.PASSWORD, "Password", "For " + host + (u.isEmpty() ? "" : " (" + u + ")"),
                        "Password", "", "Save", p -> p.isEmpty() ? "Type the password." : null, p -> {
                    boolean ok = vault.save(host, u, p);
                    if (!ok) {
                        toaster.show("It couldn't be saved on this TV.", 4000);
                        return;
                    }
                    if (saved != null) saved.run();
                    if (!askAuto) {
                        toaster.show("Sign-in saved. It will be filled in on " + host + ".", 4000);
                        return;
                    }
                    overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_key, getColor(R.color.focus)), "Sign in automatically?",
                            "When " + host + " signs you out, KTV can sign you back in.")
                            .choice(R.drawable.ic_check, "Yes, sign in automatically", () -> {
                                vault.save(host, u, p, true);
                                toaster.show("Done. KTV will sign in to " + host + " automatically.", 3500);
                                handler.postDelayed(autoCheck, 1500);   // the page on screen may be signed out right now
                            })
                            .choice(R.drawable.ic_close, "No, only fill it in", () -> {
                                vault.save(host, u, p, false);
                                toaster.show("Sign-in saved. It will be filled in on " + host + ".", 3500);
                            }));
                }))));
    }

    private void manageSignIns() {
        List<Vault.Login> all = vault.all();
        Sheet s = new Sheet(this, Ui.icon(this, R.drawable.ic_lock, getColor(R.color.focus)), "Saved sign-ins",
                !vault.isReadable() ? "Older saved sign-ins can't be read on this TV anymore."
                        : all.isEmpty() ? "None yet. When you sign in on a website, KTV offers to save it." : "Stored encrypted on this TV. Choose one to change or remove it.");
        for (Vault.Login l : all) {
            s.choice(R.drawable.ic_person, l.host + (l.user.isEmpty() ? "" : "  ·  " + l.user) + (l.auto ? "  ·  signs in automatically" : ""), () -> overlays.show(
                    new Sheet(this, Ui.icon(this, R.drawable.ic_key, getColor(R.color.focus)), l.host, l.user)
                            .choice(R.drawable.ic_edit, "Change password", () -> editSignIn(l.host, l.user, false, null))
                            .choice(R.drawable.ic_key, l.auto ? "Stop signing in automatically" : "Sign in automatically", () -> {
                                vault.save(l.host, l.user, l.pass, !l.auto);
                                toaster.show(l.auto ? "KTV will only fill it in from now on." : "Done. KTV will sign in to " + l.host + " automatically.", 3500);
                                if (!l.auto) handler.postDelayed(autoCheck, 1500);
                            })
                            .danger(R.drawable.ic_delete, "Remove", () -> {
                                vault.delete(l);
                                toaster.show("Removed.", 2000);
                            })
                            .choice(R.drawable.ic_close, "Cancel", () -> {})));
        }
        s.choice(R.drawable.ic_close, "Close", () -> {});
        overlays.show(s);
    }

    // ------------------------------------------------------------ signing in by itself

    private static final Pattern SIGN_OUT = Pattern.compile("\\b(sign|log)\\s?-?(out|off)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SIGN_IN = Pattern.compile("\\b(sign|log)\\s?-?in\\b", Pattern.CASE_INSENSITIVE);
    private String signedOutOf;                 // the site the viewer pressed "Sign out" on, until they sign in again
    private final Map<String, Long> autoQuietUntil = new HashMap<>();   // site: no sign-in by itself before then
    private String autoSite, autoReturnTo;
    private long autoStarted;                   // 0: no sign-in by itself under way
    private long autoLookedAt;
    private boolean autoSubmitted;
    private boolean autoWhenClosed;             // looked while a menu was open: again once it's closed
    private final Runnable autoCheck = this::autoSignInCheck;
    private final Runnable autoVerify = this::autoVerifyLate;

    /** Steps of signing in by itself, for adb logcat (never the name or password). */
    private static void autoLog(String what) {
        android.util.Log.i("KBrowser", "sign-in by itself: " + what);
    }

    /** A sign-in by itself for this site is under way (started less than a minute ago). */
    private boolean autoGoing(String host) {
        return autoStarted != 0 && Hosts.sameSite(host, autoSite) && SystemClock.uptimeMillis() - autoStarted < 60000;
    }

    /** Should this site sign in by itself now? */
    private boolean autoWanted(String host) {
        if (vault.automatic(host) == null) return false;
        Long quiet = autoQuietUntil.get(Hosts.site(host));
        return quiet == null || SystemClock.elapsedRealtime() >= quiet;     // (the TV's sleep counts)
    }

    private void quiet(String host, long milliseconds) {
        autoQuietUntil.put(Hosts.site(host), SystemClock.elapsedRealtime() + milliseconds);
    }

    /** The viewer pressed "Sign out" on purpose: don't sign straight back in (for half an hour). */
    private void noteSignOutClick() {
        if (!SIGN_OUT.matcher(browser.clickedText()).find()) return;
        quiet(browser.host(), 30 * 60000);
        signedOutOf = Hosts.site(browser.host());
        autoStarted = 0;
    }

    /**
     * After "Sign out", the viewer chose the page's own "Sign in" (the link or button that leads to the boxes, not the
     * one that sends them): they want back in, so the saved sign-in is used at once.
     */
    private void noteSignInClick() {
        String host = browser.host(), text = browser.clickedText();
        if (signedOutOf == null || !signedOutOf.equals(Hosts.site(host)) || SIGN_OUT.matcher(text).find() || !SIGN_IN.matcher(text).find()) return;
        browser.signIn("look", host, "", "", look -> {
            if (look.optBoolean("form") || signedOutOf == null) return;
            autoQuietUntil.remove(signedOutOf);
            signedOutOf = null;
            autoLog("asked for again");
        });
    }

    /** A page has come. On a site that signs in by itself, signed out: open its sign-in page. */
    private void autoSignInCheck() {
        autoWhenClosed = browsing && overlays.any();        // (just saved in the menus, which are still open: once they're closed)
        if (!browsing || overlays.any() || browser.isVideoMode()) return;
        String host = browser.host();
        if (host.isEmpty()) return;
        boolean going = autoGoing(host);
        if (!going && !autoWanted(host)) return;
        // One look at a time: two quick looks could both press a sign-in button that opens and closes a box.
        long now = SystemClock.uptimeMillis();
        if (now - autoLookedAt < 3000) return;
        autoLookedAt = now;
        browser.account("state", st -> {
            if (!browsing || !host.equals(browser.host())) return;
            if (going) {
                // After sending: a page without the sign-in link means it worked (else the late check decides).
                if (autoSubmitted && !st.optBoolean("signedOut")) autoDone(host);
                return;
            }
            if (!st.optBoolean("signedOut")) return;
            String to = st.optString("href"), here = browser.url();
            autoSite = host;
            autoStarted = SystemClock.uptimeMillis();
            autoSubmitted = false;
            autoReturnTo = here.equals(to) || to.isEmpty() ? null : here;
            quiet(host, 2 * 60000);                 // never more than one try every two minutes
            toaster.show("Signing in to " + Hosts.plain(host) + "…", 3000);
            autoLog("signed out on " + host + (to.isEmpty() ? ", opening its sign-in box" : ", opening " + to));
            // Then checkSignIn finds the sign-in form, fills in the saved sign-in and sends it.
            if (!to.isEmpty()) {
                browser.load(to);                    // a sign-in page
            } else {
                browser.account("open", r -> {      // a sign-in box on this page
                    autoLog(r.optBoolean("opened") ? "sign-in box opened" : "no sign-in button found");
                    if (!r.optBoolean("opened")) autoStarted = 0;
                    else for (int d : new int[]{1200, 2500, 4500}) handler.postDelayed(this::checkSignIn, d);
                });
            }
        });
    }

    /** Fills in the sign-in and presses the form's button. */
    private void autoSubmit(Vault.Login login, String host) {
        if (!autoGoing(host)) {                     // the sign-in page itself was opened
            autoSite = host;
            autoReturnTo = null;
        }
        autoStarted = SystemClock.uptimeMillis();
        autoSubmitted = true;
        quiet(host, 2 * 60000);
        autoLog("filling in");
        autoFillAndSend(login, host, 3);
        handler.removeCallbacks(autoVerify);
        handler.postDelayed(autoVerify, 15000);
    }

    /** Fills in and presses the button; if the boxes turn out empty (a box still opening), tries again. */
    private void autoFillAndSend(Vault.Login login, String host, int triesLeft) {
        handler.postDelayed(() -> {                 // let a sign-in box that has just opened settle first
            if (!browsing || !host.equals(browser.host())) return;
            browser.signIn("fill", host, login.user, login.pass, r -> {
                autoLog("filled: " + r.optBoolean("filled"));
                handler.postDelayed(() -> {
                    if (!browsing || !host.equals(browser.host())) return;
                    browser.account("submit", x -> {
                        autoLog("sent: " + x.optBoolean("submitted") + (x.optBoolean("empty") ? " (boxes still empty)" : ""));
                        if (x.optBoolean("empty") && triesLeft > 1) autoFillAndSend(login, host, triesLeft - 1);
                    });
                }, 600);
            });
        }, 500);
    }

    /** Some time after sending: still on a sign-in form, or still signed out? Then it didn't work. */
    private void autoVerifyLate() {
        if (autoStarted == 0 || !autoSubmitted || !browsing) return;
        String host = browser.host();
        if (!Hosts.sameSite(host, autoSite)) {
            autoStarted = 0;
            return;
        }
        browser.account("state", st -> browser.signIn("look", host, "", "", look -> {
            if (autoStarted == 0) return;
            if (look.optBoolean("form") || st.optBoolean("signedOut")) {
                autoStarted = 0;
                quiet(host, 10 * 60000);
                autoLog("it didn't work");
                toaster.show("Couldn't sign in to " + Hosts.plain(host) + ". Check the password in Settings > Saved sign-ins.", 7000);
            } else {
                autoDone(host);
            }
        }));
    }

    private void autoDone(String host) {
        autoLog("signed in");
        autoStarted = 0;
        handler.removeCallbacks(autoVerify);
        toaster.show("Signed in to " + Hosts.plain(host) + ".", 3000);
        String back = autoReturnTo;
        autoReturnTo = null;
        if (back != null && !back.equals(browser.url()) && Hosts.sameSite(Uri.parse(back).getHost(), host)) browser.load(back);
    }

    // ------------------------------------------------------------ settings

    private void applyPointerSettings() {
        pointer.setSpeed(new float[]{0.65f, 1f, 1.5f}[store.number("speed", 1)]);
        pointerView.setScale(store.on("bigpointer", false) ? 1.45f : 1f);
    }

    /** The app's version, as Settings shows it ("KTV 2.21"). */
    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void showSettings() {
        Sheet settings = new Sheet(this, Ui.icon(this, R.drawable.ic_settings, getColor(R.color.focus)), "Settings", "KTV " + version())
                .section("Remote")
                .setting(R.drawable.ic_link, "Arrows", () -> store.on("arrowsJump", true) ? "Jump between links" : "Move the pointer",
                        () -> store.set("arrowsJump", !store.on("arrowsJump", true)))
                .setting(R.drawable.ic_tune, "Pointer speed", () -> new String[]{"Slow", "Normal", "Fast"}[store.number("speed", 1)], () -> {
                    store.set("speed", (store.number("speed", 1) + 1) % 3);
                    applyPointerSettings();
                })
                .setting(R.drawable.ic_volume_up, "Sound when moving", () -> Sounds.LEVELS[moveSound()], () -> {
                    store.set("moveSoundLevel", (moveSound() + 1) % Sounds.LEVELS.length);
                    sounds.move(moveSound());                      // to hear it
                })
                .setting(R.drawable.ic_zoom_in, "Big pointer", () -> store.on("bigpointer", false) ? "On" : "Off", () -> {
                    store.set("bigpointer", !store.on("bigpointer", false));
                    applyPointerSettings();
                })
                .section("Videos")
                .setting(R.drawable.ic_fullscreen, "Play in full screen", () -> store.on("autofull", true) ? "On" : "Off",
                        () -> store.set("autofull", !store.on("autofull", true)))
                .setting(R.drawable.ic_pause, "Ask if still watching", () -> store.on("stillWatching", true) ? "After 3 hours" : "Off",
                        () -> store.set("stillWatching", !store.on("stillWatching", true)))
                .section("Websites")
                .setting(R.drawable.ic_shield, "Block ads and pop-ups", () -> store.on("block", true) ? "On" : "Off",
                        () -> store.set("block", !store.on("block", true)))
                .setting(R.drawable.ic_language, "Page size", () -> store.number("zoom", 100) + "%", () -> {
                    int z = store.number("zoom", 100);
                    store.set("zoom", z >= 175 ? 75 : z + 25);
                    if (browsing) browser.applyZoom();
                })
                .setting(R.drawable.ic_dark_mode, "Darken bright pages", () -> store.on("dark", false) ? "On" : "Off", () -> {
                    store.set("dark", !store.on("dark", false));
                    browser.applyDark();
                })
                .setting(R.drawable.ic_search, "Search with", () -> store.number("search", 0) == 0 ? "Google" : "DuckDuckGo",
                        () -> store.set("search", 1 - store.number("search", 0)))
                .more(R.drawable.ic_key, "Saved sign-ins", this::manageSignIns);
        if (!store.hidden().isEmpty()) settings.more(R.drawable.ic_visibility_off, "Hidden websites", this::showHidden);
        settings.section("KTV").more(R.drawable.ic_refresh, "Check for updates", () -> checkForUpdate(true))
                .more(R.drawable.ic_undo, "Restart or reset KTV", this::askRestart);
        overlays.show(settings
                .danger(R.drawable.ic_delete, "Clear browsing data", () -> overlays.show(
                        new Sheet(this, Ui.icon(this, R.drawable.ic_delete, getColor(R.color.danger)), "Clear browsing data?",
                                "This signs you out of websites. My Websites and your saved sign-ins stay.")
                                .choice(R.drawable.ic_close, "Cancel", () -> {})
                                .danger(R.drawable.ic_delete, "Clear", () -> {
                                    browser.clearData();
                                    toaster.show("Cleared.", 2000);
                                }))));
    }

    /** Something is stuck, or odd: KTV once more from the start, as it was or as new. */
    private void askRestart() {
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_undo, getColor(R.color.focus)), "Restart or reset KTV",
                "Something stuck or odd? Restart first: nothing is lost.")
                .choice(R.drawable.ic_refresh, "Restart KTV", () -> Reset.restart(this, Reset.KEEP_ALL))
                .more(R.drawable.ic_delete, "Reset KTV", this::askReset)
                .choice(R.drawable.ic_close, "Cancel", () -> {}));
    }

    private void askReset() {
        overlays.show(new Sheet(this, Ui.icon(this, R.drawable.ic_delete, getColor(R.color.danger)), "Reset KTV?",
                "KTV starts as new. Your settings, the websites you added, Continue watching, and being signed in to websites all go. "
                        + "This can't be undone.")
                .choice(R.drawable.ic_close, "Cancel", () -> {})
                .danger(R.drawable.ic_key, "Reset, keep saved sign-ins", () -> Reset.restart(this, Reset.KEEP_SIGN_INS))
                .danger(R.drawable.ic_delete, "Erase everything", () -> Reset.restart(this, Reset.KEEP_NOTHING)));
    }

    // ------------------------------------------------------------ editing the list

    private void homeHeld() {
        if (browsing || overlays.any()) return;
        Watched.Entry entry = home.selectedWatched();
        if (entry != null) {
            watched.remove(entry.url);                 // at once, nothing asked (OK plays it; watching it again brings it back)
            showWatched();
            toaster.show("Removed " + entry.title + " from Continue watching.", 2500);
            return;
        }
        int index = home.selected();
        if (home.area() != HomeScreen.TILES || index >= store.sites.size()) {
            homeTapped();
            return;
        }
        Site site = store.sites.get(index);
        Sheet sheet = new Sheet(this, HomeScreen.picture(this, icons.get(site.host()), site.name, 0xFF8A6FA8, 48), site.name, site.domain())
                .choice(R.drawable.ic_open_in_new, "Open", () -> openSite(site))
                .choice(R.drawable.ic_edit, "Rename", () -> askName("Rename", site.name, "Save", name -> {
                    site.name = name;
                    saveAndShow(index);
                }))
                .choice(R.drawable.ic_link, "Change address", () -> askAddress(site.name, site.url, url -> {
                    site.url = url;
                    saveAndShow(index);
                    icons.fetch(site.url, site.host());
                }))
                .choice(R.drawable.ic_key, "Saved sign-in", () -> {
                    List<Vault.Login> l = vault.forHost(site.host());
                    editSignIn(Hosts.plain(site.host()), l.isEmpty() ? "" : l.get(0).user, true, null);
                })
                .choice(R.drawable.ic_arrow_back, "Move earlier", () -> moveSite(site, -1))
                .choice(R.drawable.ic_arrow_forward, "Move later", () -> moveSite(site, 1));
        if (!store.usual.sections().isEmpty()) sheet.choice(R.drawable.ic_bookmark_add, "Move to another section", () -> chooseSection(site));
        overlays.show(sheet.danger(site.id == null ? R.drawable.ic_delete : R.drawable.ic_visibility_off, site.id == null ? "Remove" : "Hide", () -> overlays.show(
                        new Sheet(this, HomeScreen.picture(this, icons.get(site.host()), site.name, 0xFF8A6FA8, 48),
                                (site.id == null ? "Remove " : "Hide ") + site.name + "?", site.id == null
                                ? "You can add it again at any time."
                                : "To bring it back later, go to Settings > Hidden websites.")
                                .choice(R.drawable.ic_close, "Keep it", () -> {})
                                .danger(site.id == null ? R.drawable.ic_delete : R.drawable.ic_visibility_off, site.id == null ? "Remove" : "Hide", () -> {
                                    store.sites.remove(site);
                                    if (site.id != null) store.hide(site.id);   // one of the usual sites: it can come back
                                    saveAndShow(index);
                                })))
                .choice(R.drawable.ic_close, "Cancel", () -> {}));
    }

    private void addSite() {
        askName("Name the website", "", "Next", name -> askAddress(name, "", url -> {
            Site site = new Site(name, url);
            SiteList.Usual usual = store.usual.of(site.host());
            if (usual != null && store.find(usual.id) == null) {   // one of the usual sites, typed in
                site.id = usual.id;
                site.listed = usual.address;
                store.unhide(usual.id);
            }
            store.sites.add(site);
            saveAndShow(store.sites.size() - 1);
            icons.fetch(site.url, site.host());
        }));
    }

    /** One place earlier (-1) or later (1) among the sites of its section. */
    private void moveSite(Site site, int step) {
        int from = store.sites.indexOf(site), to = from + step;
        while (to >= 0 && to < store.sites.size() && !store.section(store.sites.get(to)).equals(store.section(site))) to += step;
        if (from < 0 || to < 0 || to >= store.sites.size()) {
            toaster.show(to < 0 ? "It's already first." : "It's already last.", 3000);
            return;
        }
        store.sites.add(to, store.sites.remove(from));
        saveAndShow(to);
    }

    /** The tile's menu: under which heading of My Websites it stands. */
    private void chooseSection(Site site) {
        String now = store.section(site);
        List<String> names = new java.util.ArrayList<>(store.usual.sections());
        names.add("");                                                      // the viewer's own
        Sheet s = new Sheet(this, HomeScreen.picture(this, icons.get(site.host()), site.name, 0xFF8A6FA8, 48), "Move " + site.name,
                "Choose a section of My Websites.");
        for (String name : names) {
            if (name.equals(now)) continue;
            s.choice(R.drawable.ic_arrow_forward, name.isEmpty() ? "Added by you" : name, () -> {
                SiteList.Usual usual = store.usual.get(site.id);
                String listed = usual == null || usual.section == null ? "" : usual.section;
                site.section = name.equals(listed) ? null : name;           // (back where the list has it: it follows the list again)
                saveAndShow(store.sites.indexOf(site));
            });
        }
        overlays.show(s.choice(R.drawable.ic_close, "Cancel", () -> {}));
    }

    private void saveAndShow(int select) {
        store.save();
        home.show(store.sites, select);
    }

    private void askName(String title, String initial, String okLabel, Consumer<String> onOk) {
        overlays.show(new Entry(this, Entry.NAME, title, "This shows under its picture on My Websites.", "For example: BBC News",
                initial, okLabel, t -> t.isEmpty() ? "Type a name." : null, onOk));
    }

    private void askAddress(String name, String initial, Consumer<String> onOk) {
        Entry e = new Entry(this, Entry.ADDRESS, "Web address", "The web address of " + name + ". Press Back to close the keyboard and pick a suggestion.", "For example: bbc.com",
                initial, "Save", t -> Site.cleanAddress(t) == null ? "Type an address like bbc.com" : null,
                t -> onOk.accept(Site.cleanAddress(t)));
        // A quick guess from the name, and the usual endings.
        String guess = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9.]", "");
        if (initial.isEmpty() && !guess.isEmpty()) {
            String full = guess.contains(".") ? guess : guess + ".com";
            e.chip(full, () -> e.acceptNow(full));
        }
        for (String end : new String[]{".com", ".org", ".net"}) e.chip(end, () -> e.setText(e.text() + end));
        overlays.show(e);
    }
}

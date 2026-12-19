package com.familybrowser.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** The web page part of the app: one WebView per opened site, plus full-screen video. */
class Browser implements Pointer.Target {
    /** A see-through picture, 1 by 1 pixel: what blocked pictures show. */
    private static final byte[] INVISIBLE_PICTURE = Base64.decode(
            "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAICRAEAOw==", Base64.DEFAULT);

    private static String withoutPart(String url) {
        int hash = url.indexOf('#');
        return hash < 0 ? url : url.substring(0, hash);
    }

    /** The same web address, give or take a #part, a closing "/", http(s) and capitals in the site name. */
    private static boolean sameAddress(String a, String b) {
        if (a == null || b == null) return false;
        Uri x = Uri.parse(withoutPart(a)), y = Uri.parse(withoutPart(b));
        return x.getHost() != null && x.getHost().equalsIgnoreCase(y.getHost())
                && noEndSlash(x.getEncodedPath()).equals(noEndSlash(y.getEncodedPath()))
                && String.valueOf(x.getEncodedQuery()).equals(String.valueOf(y.getEncodedQuery()));
    }

    private static String noEndSlash(String path) {
        return path == null ? "" : path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    interface Listener {
        void onPageStarted(String url);
        void onPageVisible();
        void onPageFinished(String url);
        /** The site showed another of its pages without loading a new one (common on video sites). */
        void onAddressChanged(String url);
        void onProgress(int percent);
        /** The page's engine stopped: it crashed, or Android closed it to free memory (crashed false). */
        void onPageCrashed(String url, boolean crashed);
        void onFullscreenChanged();
        /** network: it couldn't reach the site at all (the TV may be offline). */
        void onError(String url, String reason, boolean secure, boolean network);
        /** Something was blocked. needsViewer: the viewer has to do something (say it clearly). */
        void onBlocked(String message, boolean needsViewer);
        /** One of the usual sites has something to say in plain words (SiteFit): StreamEast's members-only games. */
        void onSiteNote(String message);
        void onLeftSite(String from, String to);
        void onAskRedirect(String to, Runnable go);
        void onClickAgain();
        void onFakePage();
        void onIcon(String host, Bitmap icon);
        void onIconUrl(String host, String url);
        /** kind: 0 = message, 1 = question, 2 = text. answer gets null for Cancel. */
        void onPageDialog(int kind, String text, String value, Consumer<String> answer);
    }

    private final Activity activity;
    private final FrameLayout frame;
    private final FrameLayout fullscreenFrame;
    private final AdBlocker adBlocker;
    private final SiteStore store;
    private final Scripts scripts;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private WebView webView;                                       // null on the start screen
    private WebView spare;                                         // made in advance so sites open fast
    private WebChromeClient.CustomViewCallback fullscreenCallback; // non-null in full screen
    private boolean filled;                                        // video stretched over the page
    private boolean failed;                                        // this page couldn't be opened

    private volatile String pageHost;                              // also read by background threads
    private volatile SiteFit fit = SiteFit.of(null);              // what this page's site gets made to measure
    private String address;                                       // the page's address, as last seen
    private volatile boolean blocking = true;
    private final java.util.concurrent.atomic.AtomicInteger blockedOnPage = new java.util.concurrent.atomic.AtomicInteger();   // counted on background threads
    private boolean started = true, timersPaused;                  // the app is in front; page scripts are stopped
    private long lastOpened, lastClick;
    private JSONObject lastProbe = new JSONObject();
    private float probeX = -1, probeY = -1;         // where lastProbe was taken
    private int pageNumber, pageDialogs, popupsBlocked;
    private String normalAgent;
    private boolean guarded;                                       // the guard script runs in every frame
    private boolean videoInFrame;                                  // the video is in another site's frame
    private final Streams streams = new Streams();
    private boolean emptyPlayer;

    Browser(Activity activity, FrameLayout frame, FrameLayout fullscreenFrame,
            AdBlocker adBlocker, SiteStore store, Scripts scripts, Listener listener) {
        this.activity = activity;
        this.frame = frame;
        this.fullscreenFrame = fullscreenFrame;
        this.adBlocker = adBlocker;
        this.store = store;
        this.scripts = scripts;
        this.listener = listener;
    }

    // ------------------------------------------------------------ opening and closing

    /** Makes a WebView ahead of time (the first one takes a second or two on a TV). */
    void prepare() {
        if (Device.small) return;                            // little memory: no page kept ready (opens a moment slower)
        if (spare == null && webView == null) {
            try {
                spare = create();
            } catch (RuntimeException e) {
                spare = null;                                // reported when a site is really opened
            }
        }
    }

    /** Opens a site in a fresh WebView, so its Back history starts empty. */
    void open(String url) {
        close();
        webView = spare != null ? spare : create();
        spare = null;
        frame.addView(webView, matchParent());
        frame.setVisibility(View.VISIBLE);
        focus();
        load(url);
    }

    /** Goes to an address the viewer chose. */
    void load(String url) {
        if (webView == null) return;
        lastOpened = SystemClock.uptimeMillis();
        applySiteSettings(Uri.parse(url).getHost());
        webView.loadUrl(url);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView create() {
        WebView w = new WebView(activity);
        resumeTimersIfPaused(w);                             // made after the app came back to the front
        // Little memory: behind another app, the page's engine is the first to go, not KTV (it opens again on return).
        if (Device.small && android.os.Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);        // video autoplay
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        // Pop-ups: ask us about every new window (see onCreateWindow), never open by script alone.
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        // On a TV (no touch screen) WebView answers every requestFocus() by focusing the page's
        // first link, and scrolls up to it: a click partway down a page then jumped to the top
        // before it landed, on whatever was under the pointer up there. The pointer never needs that.
        s.setNeedInitialFocus(false);
        // Look like normal Chrome instead of a WebView inside an app, and name the TV as Chrome on phones does:
        // "Android 10; K" and only the main version. Some sites turn away a name with "Google" in it (kisskh
        // answers its episode links with "not found" for "Google TV Streamer").
        normalAgent = s.getUserAgentString().replace("; wv", "").replace("Version/4.0 ", "")
                .replaceFirst("\\(Linux; Android [^)]*\\)", "(Linux; Android 10; K)")
                .replaceFirst("Chrome/(\\d+)[.\\d]*", "Chrome/$1.0.0.0");
        s.setUserAgentString(normalAgent);
        applyDark(s);
        guarded = FrameGuard.install(w, Scripts.NO_POPUNDERS + scripts.guard);
        w.setFocusableInTouchMode(true);
        w.setWebViewClient(new PageClient());
        w.setWebChromeClient(new ChromeClient());
        return w;
    }

    /** Cozy evenings: sites that have a dark design use it; the setting darkens the rest too. */
    private void applyDark(WebSettings s) {
        boolean on = store.on("dark", false);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            s.setAlgorithmicDarkeningAllowed(on);
        } else if (android.os.Build.VERSION.SDK_INT >= 29) {
            s.setForceDark(on ? WebSettings.FORCE_DARK_ON : WebSettings.FORCE_DARK_AUTO);
        }
    }

    void applyDark() {
        if (webView != null) applyDark(webView.getSettings());
        if (spare != null) applyDark(spare.getSettings());
    }

    private void applySiteSettings(String host) {
        pageHost = host;
        fit = fitOf(host);
        blocking = store.adsBlocked(host);
        String agent = normalAgent;
        if (store.desktop(host)) {
            agent = normalAgent.replaceFirst("\\([^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile ", " ");
        }
        if (!agent.equals(webView.getSettings().getUserAgentString())) {
            webView.getSettings().setUserAgentString(agent);
        }
    }

    /** Closes the page completely, which also stops any sound. */
    void close() {
        exitFullscreen();
        filled = false;
        pageNumber++;
        pageHost = null;
        if (webView == null) return;
        WebView old = webView;
        webView = null;
        frame.removeView(old);
        frame.setVisibility(View.GONE);
        old.stopLoading();
        old.destroy();
        CookieManager.getInstance().flush();                 // keep logins
    }

    void destroy() {
        close();
        if (spare != null) spare.destroy();
        spare = null;
    }

    void focus() {
        if (webView != null) webView.requestFocus();
    }

    boolean canGoBack() {
        return webView != null && webView.canGoBack();
    }

    boolean canGoForward() {
        return webView != null && webView.canGoForward();
    }

    boolean goBack() {
        if (!canGoBack()) return false;
        webView.goBack();
        return true;
    }

    void goForward() {
        if (canGoForward()) webView.goForward();
    }

    void reload() {
        if (webView == null) return;
        lastOpened = SystemClock.uptimeMillis();
        applySiteSettings(Uri.parse(url()).getHost());
        webView.reload();
    }

    String url() {
        String u = webView == null ? null : webView.getUrl();
        return u == null ? "" : u;
    }

    String host() {
        String h = Uri.parse(url()).getHost();
        return h == null ? "" : h.toLowerCase(Locale.ROOT);
    }

    String title() {
        String t = webView == null ? null : webView.getTitle();
        return t == null || t.isEmpty() ? host() : t;
    }

    void onStart() {
        started = true;
        if (webView != null) webView.onResume();
        resumeTimersIfPaused(webView != null ? webView : spare);
    }

    void onStop() {
        started = false;
        WebView any = webView != null ? webView : spare;
        if (webView != null) {
            webView.onPause();                               // stops video when leaving the app
            CookieManager.getInstance().flush();
        }
        // onPause() doesn't stop page scripts: ad scripts would keep the TV's processor and
        // memory busy behind other apps (and get KBrowser closed). Stop them until we're back.
        // (Timers are shared by every WebView in the app; any one of them can pause or resume them.)
        if (any != null) {
            any.pauseTimers();
            timersPaused = true;
        }
    }

    /** Back in front: let page scripts run again (with the first WebView there is). */
    private void resumeTimersIfPaused(WebView any) {
        if (!timersPaused || !started || any == null) return;
        any.resumeTimers();
        timersPaused = false;
    }

    /** The TV is short of memory: let go of everything that can be made again. */
    void trimMemory() {
        if (spare != null) {
            spare.destroy();
            spare = null;
        }
        if (webView != null) webView.clearCache(false);
    }

    /** Forgets cookies, saved pages and site storage. */
    void clearData() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        android.webkit.WebStorage.getInstance().deleteAllData();
        prepare();
        WebView w = webView != null ? webView : spare;
        if (w != null) w.clearCache(true);
    }

    // ------------------------------------------------------------ page scripts

    private void run(String js, Consumer<String> result) {
        if (webView != null) webView.evaluateJavascript(js, result == null ? null : result::accept);
    }

    /** Runs a task later, unless another page has been opened by then. */
    private void later(int milliseconds, Runnable task) {
        int number = pageNumber;
        handler.postDelayed(() -> {
            if (number == pageNumber && webView != null) task.run();
        }, milliseconds);
    }

    /** Asks what is under a point of the screen. */
    void probe(float x, float y, boolean removeTrap, Consumer<JSONObject> answer) {
        if (webView == null || webView.getWidth() == 0 || webView.getHeight() == 0 || isFullscreen()) return;
        run(Scripts.call(scripts.probe, x / webView.getWidth(), y / webView.getHeight(), removeTrap), raw -> {
            lastProbe = Scripts.result(raw);
            probeX = x;
            probeY = y;
            answer.accept(lastProbe);
        });
    }

    /**
     * Where a click at (x, y) should land: the nearest link or button when (x, y) just misses
     * one, as seen when the pointer came to rest there; null to click right where it is.
     * When it moves the click, what follows is judged as a click on that link or button
     * (not on the empty spot), so its page opens without "Leave this website?" or a block.
     */
    float[] nearMiss(float x, float y) {
        JSONObject snap = lastProbe.optJSONObject("snap");
        if (snap == null || webView == null || Math.abs(x - probeX) > 1 || Math.abs(y - probeY) > 1) return null;
        float[] at = {(float) snap.optDouble("fx") * webView.getWidth(), (float) snap.optDouble("fy") * webView.getHeight()};
        JSONObject hit = new JSONObject();
        try {
            hit.put("kind", "click").put("href", snap.optString("href")).put("text", snap.optString("text"));
        } catch (JSONException ignored) {
            // put() only throws for bad numbers; these are strings.
        }
        lastProbe = hit;
        probeX = at[0];
        probeY = at[1];
        return at;
    }

    /** Ads and trackers blocked since this page started loading. */
    int blockedOnPage() {
        return blockedOnPage.get();
    }

    int pageNumber() {
        return pageNumber;
    }

    /**
     * Arrow jumping: the nearest thing to click from (x, y) that way ('up', 'down', 'left', 'right'),
     * or 'forget' when the pointer moved on its own. The answer is jump.js's (0..1 of the screen).
     */
    void jump(float x, float y, String direction, Consumer<JSONObject> answer) {
        if (webView == null || webView.getWidth() == 0 || webView.getHeight() == 0 || isFullscreen()) return;
        run(INSTANTLY_BEFORE + Scripts.call(scripts.jump, x / webView.getWidth(), y / webView.getHeight(), direction)
                + INSTANTLY_AFTER, raw -> {
            if (answer != null) answer.accept(Scripts.result(raw));
        });
    }

    /**
     * Around a jump: the page scrolls at once, not smoothly, so the outline goes where the thing ends up. (On pages
     * with "scroll-behavior: smooth", ppv.st's, the thing brought into view was measured before it moved: the
     * outline sat on an empty spot under the site's header.) Google TV only, around the shared jump.js.
     */
    private static final String INSTANTLY_BEFORE = "(function(){var d=document.documentElement,b=document.body,"
            + "ds=d.style.scrollBehavior,bs=b?b.style.scrollBehavior:'';d.style.scrollBehavior='auto';"
            + "if(b)b.style.scrollBehavior='auto';try{var kbJumped=";   // (not "return": the script starts with comments)
    private static final String INSTANTLY_AFTER = ";return kbJumped;}finally{d.style.scrollBehavior=ds;if(b)b.style.scrollBehavior=bs;}})()";

    /**
     * Where the thing last jumped to is now (jump.js keeps it): {l, t, w, h} as 0..1 of the screen; {off: "up"} or
     * {off: "down"} when it's off the screen that way; {} if there's none. (Google TV only: reads jump.js's state
     * without changing the shared script.)
     */
    void jumped(Consumer<JSONObject> answer) {
        if (webView == null || isFullscreen()) {
            answer.accept(new JSONObject());
            return;
        }
        run("(function(){var s=window.__kbJump,e=s&&s.jumped;if(!e||!e.isConnected)return '{}';"
                + "var r=e.getBoundingClientRect(),v=window.visualViewport,vw=v?v.width:innerWidth,vh=v?v.height:innerHeight,"
                + "ox=v?v.offsetLeft:0,oy=v?v.offsetTop:0,l=r.left-ox,t=r.top-oy;"
                + "if(r.width<1||r.height<1)return '{}';var c=getComputedStyle(e);"
                + "if(c.visibility==='hidden'||+c.opacity<0.1)return '{}';if(t+r.height<=0)return '{\"off\":\"up\"}';"
                + "if(t>=vh)return '{\"off\":\"down\"}';if(l+r.width<=0||l>=vw)return '{}';"
                // covered or fading out (a menu closing): not there for the viewer
                + "var h=document.elementFromPoint(Math.min(vw-1,Math.max(0,l+r.width/2))+ox,Math.min(vh-1,Math.max(0,t+r.height/2))+oy);"
                + "if(!h||!(h===e||e.contains(h)||h.contains(e)||(e.tagName==='VIDEO'&&e.parentElement&&e.parentElement.contains(h))))return '{}';"
                + "return JSON.stringify({l:l/vw,t:t/vh,w:r.width/vw,h:r.height/vh});})()",
                raw -> answer.accept(Scripts.result(raw)));
    }

    /**
     * Players on the page (Google TV only, beside the shared scripts): fx >= 0: the player under that point (0..1 of
     * the screen); fx < 0: the page's main player, the biggest one in view (not a little advert). Answers its box
     * {l, t, w, h} as 0..1 of the screen, or {}.
     */
    private static final String PLAYERS = "(function(fx,fy){var v=window.visualViewport,vw=v?v.width:innerWidth,"
            + "vh=v?v.height:innerHeight,ox=v?v.offsetLeft:0,oy=v?v.offsetTop:0,best=null;"
            + "function box(e){var r=e.getBoundingClientRect(),l=Math.max(r.left-ox,0),t=Math.max(r.top-oy,0),"
            + "rr=Math.min(r.right-ox,vw),b=Math.min(r.bottom-oy,vh);if(rr-l<100||b-t<60)return null;"
            + "return {l:(r.left-ox)/vw,t:(r.top-oy)/vh,w:r.width/vw,h:r.height/vh,seen:(rr-l)*(b-t)/(vw*vh)};}"
            + "function player(e){return /^(VIDEO|IFRAME|EMBED|OBJECT)$/.test(e.tagName)&&e.offsetWidth>200;}"
            + "if(fx>=0){var ns=document.elementsFromPoint(fx*vw+ox,fy*vh+oy);"
            + "for(var i=0;i<ns.length;i++)if(player(ns[i])){best=box(ns[i]);break;}}"
            + "else{var all=document.querySelectorAll('video,iframe,embed,object');for(var j=0;j<all.length;j++){"
            + "if(!player(all[j]))continue;var b2=box(all[j]);if(b2&&(!best||b2.seen>best.seen))best=b2;}"
            + "if(best&&best.seen<0.12)best=null;}"
            + "return JSON.stringify(best||{});})";

    void playerAt(float x, float y, Consumer<JSONObject> answer) {
        players(x / Math.max(1, webView == null ? 1 : webView.getWidth()), y / Math.max(1, webView == null ? 1 : webView.getHeight()), answer);
    }

    void mainPlayer(Consumer<JSONObject> answer) {
        players(-1, -1, answer);
    }

    private void players(float fx, float fy, Consumer<JSONObject> answer) {
        if (webView == null || isFullscreen()) {
            answer.accept(new JSONObject());
            return;
        }
        run(PLAYERS + "(" + fx + "," + fy + ")", raw -> answer.accept(Scripts.result(raw)));
    }

    /** The site's own search box, or the button that opens one (search.js): {kind, l, t, w, h} or {none}. */
    void findSearch(Consumer<JSONObject> answer) {
        if (webView == null || isFullscreen()) {
            answer.accept(new JSONObject());
            return;
        }
        run(Scripts.call(scripts.search), raw -> answer.accept(Scripts.result(raw)));
    }

    /** Clicks the site's own "next episode" button (next.js): false when the page has none. */
    void siteNext(Consumer<Boolean> done) {
        if (webView == null) {
            done.accept(false);
            return;
        }
        run(Scripts.call(scripts.next), raw -> done.accept("\"clicked\"".equals(raw)));
    }

    /** Called just before OK clicks. Removes invisible ad links stretched over the page. */
    void beforeClick(float x, float y) {
        lastClick = SystemClock.uptimeMillis();
        // lastProbe stays: the look taken when the pointer came to rest here is what the page's
        // next step is judged by, and on a fast TV that step can come before this new look.
        if (blocking) probe(x, y, true, p -> {
            if (p.optBoolean("trap")) listener.onBlocked("Blocked a pop-up trap. Press OK again.", true);
        });
    }

    /** Did the viewer's last click land right on a video, or on a big embedded player? */
    boolean clickedPlayer() {
        return lastProbe.optBoolean("player");
    }

    /** command: state, toggle, play, start, pause, sound, seek, fill, unfill. */
    /** A moment of the page's own video, drawn by the page (Frames.PAGE_PICTURE): a "data:" address, or "". */
    void picture(Consumer<String> answer) {
        int page = pageNumber;
        run(Frames.PAGE_PICTURE, raw -> {
            if (page != pageNumber || raw == null || raw.length() < 40) return;
            try {
                Object v = new org.json.JSONTokener(raw).nextValue();
                if (v instanceof String) answer.accept((String) v);
            } catch (JSONException e) {
                // not a picture
            }
        });
    }

    void video(String command, int number, Consumer<JSONObject> answer) {
        int page = pageNumber;
        run(Scripts.call(scripts.video, command, number), raw -> {
            if (page != pageNumber) return;
            JSONObject state = Scripts.result(raw);
            boolean was = filled;
            filled = state.optBoolean("filled");
            if (was != filled) listener.onFullscreenChanged();
            videoInFrame = !state.optBoolean("found");
            if (videoInFrame && !"fill".equals(command) && !"unfill".equals(command)) framedVideo(command, number, state, answer);
            else if (answer != null) answer.accept(liveHere(state));
        });
    }

    /** Asks the guard scripts inside frames; their answers need a moment to arrive. */
    private void framedVideo(String command, int number, JSONObject page, Consumer<JSONObject> answer) {
        run(Scripts.guardCall("ask('" + command + "'," + number + ")"), null);
        later(170, () -> run(Scripts.guardCall("answer()"), raw -> {
            JSONObject state = Scripts.result(raw);
            try {
                state.put("inFrame", state.optBoolean("found"));
                for (String k : new String[]{"filled", "frame", "page", "x", "y"}) state.put(k, page.opt(k));
                state.put("wide", state.optBoolean("found") ? 1 : 0);
                state.put("area", state.optBoolean("found") ? 0.5 : 0);
            } catch (JSONException e) {
                // plain values can't fail
            }
            if (answer != null) answer.accept(liveHere(state));
        }));
    }

    /** On a site with only live games (SiteFit.live), a video found is live, whatever length it says. */
    private JSONObject liveHere(JSONObject state) {
        if (fit.live() && state.optBoolean("found")) {
            try {
                state.put("live", true);
            } catch (JSONException e) {
                // a plain value can't fail
            }
        }
        return state;
    }

    /**
     * Real full screen: only the video, nothing from the page on top of it. Browsers allow
     * this only after a real click, so the guard puts an invisible sheet over the page and
     * the app taps it once. If the site refuses, the player is stretched over the page instead.
     */
    /** The last full screen was turned down because the page's player had no video in it yet. */
    boolean emptyPlayer() {
        return emptyPlayer;
    }

    void fullScreen(Pointer pointer, Consumer<Boolean> done) {
        emptyPlayer = false;
        // Ad layers first: one can play a video of its own (StreamEast's "Finds Under $5"), and that is not the video
        // to fill the TV with. If any went, a moment for the page's own player to be the one found.
        clearAds(gone -> {
            if (gone) later(900, () -> fullScreenNow(pointer, done));
            else fullScreenNow(pointer, done);
        });
    }

    private void fullScreenNow(Pointer pointer, Consumer<Boolean> done) {
        video("state", 0, s -> {
            boolean framed = s.optBoolean("inFrame") || (!s.optBoolean("found") && s.optBoolean("frame"));
            emptyPlayer = !framed && s.optBoolean("found") && s.optBoolean("empty");
            // An empty player (kisskh's on a show's page) would fill the TV with black, and go into Continue watching
            // under this page's name (the Apple TV's 1.9.8): not that.
            if ((!s.optBoolean("found") && !framed) || emptyPlayer) {
                done.accept(false);
                return;
            }
            float x = (float) s.optDouble("x", 0.5), y = (float) s.optDouble("y", 0.5);
            Runnable wholeFrame = () -> {
                run(Scripts.call(scripts.video, "fullframe", Scripts.TOKEN), r -> later(60, () -> pointer.tapAt(0.5f, 0.5f)));
                later(700, () -> finishFull(done, 10));
            };
            if (!framed) {
                run(Scripts.call(scripts.video, "full", Scripts.TOKEN), r -> later(60, () -> pointer.tapAt(0.5f, 0.5f)));
                later(700, () -> finishFull(done, 10));
            } else if (s.optBoolean("inFrame")) {
                // First ask for just the video inside the frame (its guard catches the tap), then
                // for the whole frame.
                run(Scripts.guardCall("ask('full',0)"), null);
                later(200, () -> pointer.tapAt(x, y));
                later(700, () -> whenFull(done, 10, wholeFrame));
            } else {
                // The frame's guard isn't answering, so nothing in there would catch a tap: a tap on
                // the site's player could pause it or set off an ad. Enlarge the whole frame instead.
                wholeFrame.run();
            }
        });
    }

    /**
     * Waits a little for the switch to full screen (busy TVs can take a few seconds), then
     * stretches the player instead. Waits longer than the guard keeps its sheet (3 s), so a
     * late switch can't come after the stretch.
     */
    private void finishFull(Consumer<Boolean> done, int looksLeft) {
        whenFull(done, looksLeft, () -> stretch(done));
    }

    /** Looks every quarter second whether full screen began; if it never does, runs otherwise. */
    private void whenFull(Consumer<Boolean> done, int looksLeft, Runnable otherwise) {
        if (isFullscreen()) done.accept(true);
        else if (looksLeft > 0) later(250, () -> whenFull(done, looksLeft - 1, otherwise));
        else otherwise.run();
    }

    private void stretch(Consumer<Boolean> done) {
        video("fill", 0, s -> done.accept(s.optBoolean("filled")));
    }

    /** The address of a video stream this page has loaded, for the TV player; or null. */
    Streams.Stream stream() {
        return streams.best();
    }

    /** The stream from before the page last changed its address by script; only for a video still playing. */
    Streams.Stream earlierStream() {
        return streams.earlier();
    }

    /** Takes ad layers away (one can play a video of its own), then answers whether any went. */
    void clearAds(Consumer<Boolean> done) {
        run(Scripts.guardCall("clearAds()"), raw -> {
            boolean gone = raw != null && raw.replace("\"", "").matches("[1-9]\\d*");
            if (gone) streams.forgetClips();            // a clip seen so far may have been the ad's video
            done.accept(gone);
        });
    }

    /** Collects what the guard did since the last time, and tells the viewer. */
    void collectGuard() {
        if (!blocking || webView == null) return;
        run(Scripts.guardCall("take()"), raw -> {
            JSONObject f = Scripts.result(raw);
            if (f.optBoolean("again")) listener.onClickAgain();
            if (f.optBoolean("fakePage")) {
                listener.onFakePage();
                return;
            }
            popupsBlocked += f.optInt("popups");
            if (f.optInt("boxes") > 0) listener.onBlocked("Removed a fake box", false);
            else if (f.optInt("shields") > 0) listener.onBlocked("Removed " + f.optInt("shields") + (f.optInt("shields") == 1 ? " hidden ad layer" : " hidden ad layers"), false);
            else if (f.optInt("popups") > 0) sayPopups();
        });
    }

    private void sayPopups() {
        listener.onBlocked(popupsBlocked == 1 ? "Blocked a pop-up" : "Blocked " + popupsBlocked + " pop-ups", false);
    }

    int popupsBlocked() {
        return popupsBlocked;
    }

    /** Hides the box under a point. The answer says what was hidden ("" = nothing). */
    void zap(float x, float y, Consumer<String> answer) {
        if (webView == null || webView.getWidth() == 0) return;
        run(Scripts.call(scripts.zap, x / webView.getWidth(), y / webView.getHeight()), raw -> {
            String selector = "";
            try {
                Object o = new JSONTokener(raw == null ? "null" : raw).nextValue();
                if (o instanceof String) selector = (String) o;
            } catch (JSONException e) {
                // nothing hidden
            }
            if (!selector.trim().isEmpty()) store.addRemoved(host(), selector);
            answer.accept(selector);
        });
    }

    void signIn(String command, String host, String user, String pass, Consumer<JSONObject> answer) {
        run(Scripts.call(scripts.signin, command, host, user, pass), raw -> answer.accept(Scripts.result(raw)));
    }

    /** command: "state" (signed in or out, and the sign-in link) or "submit" (presses the form's button). */
    void account(String command, Consumer<JSONObject> answer) {
        run(Scripts.call(scripts.account, command), raw -> answer.accept(Scripts.result(raw)));
    }

    /** The words on what the viewer's last click was on (as seen when the pointer came to rest there). */
    String clickedText() {
        return lastProbe.optString("text");
    }

    void applyZoom() {
        run(Scripts.call(scripts.zoom, store.zoom(host()) / 100f), null);
    }

    /** Older WebViews can't run the guard in every frame: then at least run it in the page itself. */
    private void lateGuard() {
        if (!guarded && blocking) run(scripts.guard, null);
    }

    /** One of the usual sites (by its list id, wherever it has moved to): its made-to-measure extras. */
    private SiteFit fitOf(String host) {
        SiteList.Usual u = host == null ? null : store.usual.of(host);
        return SiteFit.of(u == null ? null : u.id);
    }

    /** The usual site's own clean-up and touches (SiteFit): clutter hidden, subtitles. Kept up as the page changes. */
    private void applyFit() {
        SiteFit f = fit;
        String css = f.css();
        if (webView == null) return;
        if (!css.isEmpty()) {
            run("(function(c){var s=document.getElementById('fb-fit');if(!s){s=document.createElement('style');s.id='fb-fit';"
                    + "(document.head||document.documentElement).appendChild(s);}if(s.textContent!==c)s.textContent=c;})("
                    + JSONObject.quote(css) + ")", null);
        }
        if (f.script == null) return;
        int page = pageNumber;
        run(f.script, said -> {
            if (page != pageNumber || !"\"members\"".equals(said)) return;
            listener.onSiteNote("StreamEast shows this game only to its paying members. Try another game, or CrackStreams.");
        });
    }

    /** Hides known ad boxes on the page. */
    private void hideAdBoxes() {
        if (!blocking || webView == null) return;
        String host = host();
        List<String> boxes = adBlocker.boxesForSite(host);
        boxes.addAll(store.removed(host));
        run(Scripts.call(scripts.hide, "fb-hide-site", new JSONArray(boxes)), null);
        hideNamedBoxes();
    }

    private void hideNamedBoxes() {
        if (!blocking) return;
        run(Scripts.call(scripts.names), raw -> {
            List<String> names = new ArrayList<>();
            try {
                Object text = new JSONTokener(raw).nextValue();
                if (!(text instanceof String)) return;
                JSONArray array = new JSONArray((String) text);
                for (int i = 0; i < array.length(); i++) names.add(array.getString(i));
            } catch (JSONException e) {
                return;
            }
            List<String> boxes = adBlocker.adBoxes(names);
            if (!boxes.isEmpty()) run(Scripts.call(scripts.hide, "fb-hide-any", new JSONArray(boxes)), null);
            run(Scripts.call(scripts.boxes), null);          // then close up the room they kept
        });
    }

    @Override
    public void scrollSideways(float x, float y, float pixels) {
        if (webView == null || isFullscreen() || webView.getWidth() == 0 || webView.getHeight() == 0) return;
        run(Scripts.call(scripts.sideways, x / webView.getWidth(), y / webView.getHeight(),
                pixels / webView.getWidth()), null);
    }

    // ------------------------------------------------------------ full screen

    @Override
    public View touchTarget() {
        return isFullscreen() ? fullscreenFrame : webView;
    }

    boolean isFullscreen() {
        return fullscreenCallback != null;
    }

    /** A video fills the TV, either really full screen or stretched over the page. */
    boolean isVideoMode() {
        return isFullscreen() || filled;
    }

    boolean isFilled() {
        return filled;
    }

    boolean exitFullscreen() {
        if (fullscreenCallback == null) return false;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenCallback = null;                           // makes a second call do nothing
        fullscreenFrame.removeAllViews();
        fullscreenFrame.setVisibility(View.GONE);
        callback.onCustomViewHidden();                       // tell the page
        focus();
        listener.onFullscreenChanged();
        return true;
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static boolean isWeb(String scheme) {
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    // ------------------------------------------------------------ what pages may do

    private final class PageClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String scheme = uri.getScheme();
            if (!isWeb(scheme)) {
                boolean allowed = "about".equals(scheme) || "data".equals(scheme)
                        || "blob".equals(scheme) || "javascript".equals(scheme);
                return !allowed;                             // true = ignore (intent:, market:, ...)
            }
            if (!request.isForMainFrame() || view != webView) return false;
            String to = uri.getHost(), from = host();
            if (blocking && adBlocker.isAdPage(to)) {
                listener.onBlocked("Blocked an ad page", false);
                return true;
            }
            if (!from.isEmpty() && !Hosts.sameSite(from, to)) {
                long now = SystemClock.uptimeMillis();
                // Some sites take a few seconds to follow a clicked link (they fetch first, then go).
                boolean byViewer = request.hasGesture() || now - lastClick < 5000 || now - lastOpened < 10000
                        || (now - lastClick < 20000 && clickedLinkTo(to));
                if (blocking && !request.isRedirect() && !byViewer) {
                    if (isVideoMode()) {
                        // Watching: a page that sends the TV away by itself (StreamEast's ad script does, half a minute in)
                        // is stopped without a question over the game (the Apple TV's rule since 1.9.7).
                        listener.onBlocked("Blocked a redirect to " + Hosts.plain(to), false);
                        return true;
                    }
                    listener.onAskRedirect(to, () -> load(uri.toString()));
                    return true;
                }
                if (blocking && !request.isRedirect() && now - lastClick < 2500 && now - lastOpened > 3000 && !wantedLink(to)) {
                    // The click wasn't on a link to that place: the page is trying to take over.
                    if (lastProbe.optBoolean("player") || "none".equals(lastProbe.optString("kind"))) {
                        listener.onBlocked("Blocked a redirect to " + Hosts.plain(to), false);
                        run(Scripts.guardCall("hijack()"), null);
                    } else {
                        listener.onAskRedirect(to, () -> load(uri.toString()));
                    }
                    return true;
                }
                if (!request.isRedirect() && now - lastOpened > 10000) listener.onLeftSite(from, to);
            }
            return false;
        }

        /** Did the last click hit a visible link to this website? */
        private boolean clickedLinkTo(String to) {
            String href = lastProbe.optString("href");
            return !href.isEmpty() && !lastProbe.optBoolean("trap") && Hosts.sameSite(Uri.parse(href).getHost(), to);
        }

        /** Did the last click hit a visible link to this place, or is it a well-known sign-in or payment page? */
        private boolean wantedLink(String to) {
            if (clickedLinkTo(to)) return true;
            return java.util.Arrays.asList("google.com", "apple.com", "facebook.com", "microsoftonline.com", "live.com",
                    "amazon.com", "paypal.com", "yahoo.com", "youtube.com").contains(Hosts.site(to));
        }

        /** Runs on a background thread. */
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (!blocking && !request.isForMainFrame()) streams.look(request.getUrl(), request.getRequestHeaders());
            if (!blocking || request.isForMainFrame()) return null;
            Uri uri = request.getUrl();
            String host = uri.getHost();
            byte[] standIn = adBlocker.standIn(host, uri.getPath());
            if (standIn != null) {
                blockedOnPage.incrementAndGet();
                Map<String, String> headers = new HashMap<>();
                String origin = request.getRequestHeaders() == null ? null : request.getRequestHeaders().get("Origin");
                headers.put("Access-Control-Allow-Origin", origin == null ? "*" : origin);
                if (origin != null) headers.put("Access-Control-Allow-Credentials", "true");
                headers.put("Cross-Origin-Resource-Policy", "cross-origin");
                headers.put("Cache-Control", "no-store");
                return new WebResourceResponse("application/javascript", "utf-8", 200, "OK",
                        headers, new ByteArrayInputStream(standIn));
            }
            if (adBlocker.isBlocked(host, pageHost) || fit.blocks(host)) {
                blockedOnPage.incrementAndGet();
                return blockedAnswer(request);
            }
            streams.look(uri, request.getRequestHeaders());
            return null;                                     // load normally
        }

        /**
         * What a blocked request gets back. Pictures get an invisible one, so no broken-picture
         * marks appear. Everything else fails, as with the usual ad blockers: a site that waits
         * for its ad script then notices it's missing and carries on without it (it starts the
         * video, say). An empty "success" made some players wait for the ads forever.
         */
        private WebResourceResponse blockedAnswer(WebResourceRequest request) {
            Map<String, String> headers = request.getRequestHeaders();
            String accept = null;
            if (headers != null) {
                for (Map.Entry<String, String> h : headers.entrySet()) {
                    if ("accept".equalsIgnoreCase(h.getKey())) accept = h.getValue();
                }
            }
            if (accept != null && accept.startsWith("image/")) {
                return new WebResourceResponse("image/gif", null, 200, "OK", new HashMap<>(),
                        new ByteArrayInputStream(INVISIBLE_PICTURE));
            }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Blocked", new HashMap<>(),
                    new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            if (view != webView) return;
            // Some pages push you forward again when you press Back. Then skip that page:
            // go to the one before it (whether the page replaced itself in the history or not).
            pageNumber++;
            blockedOnPage.set(0);
            pageDialogs = 0;
            popupsBlocked = 0;
            streams.clear();
            if (filled) {
                filled = false;
                listener.onFullscreenChanged();
            }
            String host = Uri.parse(url).getHost();
            // For finding out on the TV (adb logcat -s KBrowser) why a page came back by itself.
            Log.i("KBrowser", "page: " + host + (sameAddress(url, address) ? " (the same page again)" : ""));
            pageHost = host;
            fit = fitOf(host);
            address = url;
            failed = false;
            view.setVisibility(View.VISIBLE);
            blocking = store.adsBlocked(host);
            lateGuard();
            listener.onPageStarted(url);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            if (view != webView || url == null || isReload) return;
            String before = address;
            address = url;
            if (before == null || withoutPart(before).equals(withoutPart(url))) return;   // same page, or only its #part
            streams.addressChanged();       // the last show's stream isn't this one's (kisskh changes shows by script)
            // A page that changes itself brings new ad boxes, a little after the change.
            later(1500, Browser.this::hideNamedBoxes);
            later(5000, Browser.this::hideNamedBoxes);
            later(1500, Browser.this::applyFit);            // a site that changes pages by script (kisskh)
            listener.onAddressChanged(url);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (view != webView) return;
            lateGuard();
            applyZoom();
            hideAdBoxes();
            applyFit();
            listener.onPageVisible();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view != webView) return;
            if (failed) {
                listener.onPageFinished(url);
                return;
            }
            applyZoom();
            hideAdBoxes();
            applyFit();
            later(2000, Browser.this::hideNamedBoxes);       // boxes that appear a little later
            later(6000, Browser.this::hideNamedBoxes);
            if (!blocking) run(Scripts.guardCall("off(true)"), null);
            later(700, Browser.this::collectGuard);
            later(4500, Browser.this::collectGuard);
            listener.onPageFinished(url);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view != webView || !request.isForMainFrame()) return;
            String reason;
            switch (error.getErrorCode()) {
                case ERROR_HOST_LOOKUP: reason = "There is no website at this address, or the TV is offline."; break;
                case ERROR_TIMEOUT: reason = "The website took too long to answer."; break;
                case ERROR_CONNECT: case ERROR_IO: reason = "The TV couldn't reach the website."; break;
                case ERROR_FAILED_SSL_HANDSHAKE: reason = "The website's security didn't work."; break;
                default: reason = "Something went wrong while opening it.";
            }
            int code = error.getErrorCode();
            boolean network = code == ERROR_HOST_LOOKUP || code == ERROR_TIMEOUT || code == ERROR_CONNECT || code == ERROR_IO
                    || code == ERROR_UNKNOWN;                // (how some engines report "no internet")
            failed = true;
            // The web view's own error page is full of technical words: the app's calm
            // background shows behind the explanation instead, until the next page starts.
            view.setVisibility(View.INVISIBLE);
            listener.onError(request.getUrl().toString(), reason, "https".equals(request.getUrl().getScheme()), network);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler ssl, SslError error) {
            ssl.cancel();
            if (view == webView && Hosts.sameSite(Uri.parse(error.getUrl()).getHost(), pageHost)) {
                listener.onError(error.getUrl(), "Its security certificate isn't valid, so it may not be safe.", false, false);
            }
        }

        @Override
        @android.annotation.TargetApi(26)                 // Android only calls this from version 8 on
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // Without this the whole app would be closed by Android.
            if (view == webView) {
                listener.onPageCrashed(address, detail.didCrash());
            } else {
                if (view == spare) spare = null;
                view.destroy();
            }
            return true;
        }
    }

    private final class ChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int percent) {
            if (view == webView) listener.onProgress(percent);
        }

        @Override
        public void onReceivedIcon(WebView view, Bitmap icon) {
            if (view == webView) listener.onIcon(host(), icon);
        }

        @Override
        public void onReceivedTouchIconUrl(WebView view, String url, boolean precomposed) {
            if (view == webView) listener.onIconUrl(host(), url);
        }

        /**
         * A page wants a new window. Never open one. If the viewer clicked a real link
         * (target="_blank"), open that link in this window; anything else is a pop-up.
         */
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message result) {
            if (view != webView) return false;
            if (!isUserGesture || lastProbe.optBoolean("trap")) {
                popup();
                return false;
            }
            Handler h = new Handler(Looper.getMainLooper(), message -> {
                String link = message.getData().getString("url");
                Uri uri = link == null || link.isEmpty() ? null : Uri.parse(link);
                if (view != webView) return true;
                if (uri == null || !isWeb(uri.getScheme()) || (blocking && adBlocker.isAdPage(uri.getHost()))) {
                    popup();
                } else if (!openedByClick(link)) {
                    Log.i("KBrowser", "new window: blocked, not the link that was clicked (" + uri.getHost() + ")");
                    popup();
                } else {
                    Log.i("KBrowser", "new window: opened here (" + uri.getHost() + ")");
                    view.loadUrl(link);
                }
                return true;
            });
            view.requestFocusNodeHref(h.obtainMessage());
            return false;
        }

        /**
         * Did the viewer's click ask for this link in a new window? WebView only says which link
         * was under the last tap, and that can be left over from an earlier tap. Opening it then
         * is wrong: a click on a player that sets off an ad window would reload the page (back to
         * its top, the video gone) or open an old link. So only the link the click was on counts,
         * and never the page that is already showing.
         */
        private boolean openedByClick(String link) {
            String clicked = lastProbe.optString("href");
            if (clicked.isEmpty() || lastProbe.optBoolean("trap") || !sameAddress(link, clicked)) return false;
            return webView == null || !sameAddress(link, webView.getUrl());
        }

        private void popup() {
            popupsBlocked++;
            sayPopups();
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (fullscreenCallback != null || webView == null) {
                callback.onCustomViewHidden();
                return;
            }
            fullscreenCallback = callback;
            fullscreenFrame.addView(view, matchParent());
            fullscreenFrame.setVisibility(View.VISIBLE);
            listener.onFullscreenChanged();
        }

        @Override
        public void onHideCustomView() {
            exitFullscreen();
        }

        /** Stops the grey "play" placeholder from flashing up before videos. */
        @Override
        public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }

        /** Allows protected video; camera, microphone and the rest stay off. */
        @Override
        public void onPermissionRequest(PermissionRequest request) {
            for (String r : request.getResources()) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) {
                    request.grant(new String[]{r});
                    return;
                }
            }
            request.deny();
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            if (tooMany(view, result)) return true;
            listener.onPageDialog(0, message, null, a -> result.confirm());
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
            if (tooMany(view, result)) return true;
            listener.onPageDialog(1, message, null, a -> {
                if (a != null) result.confirm();
                else result.cancel();
            });
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message, String value, JsPromptResult result) {
            if (tooMany(view, result)) return true;
            listener.onPageDialog(2, message, value, a -> {
                if (a != null) result.confirm(a);
                else result.cancel();
            });
            return true;
        }

        /** "Are you sure you want to leave?" - the viewer already pressed Back, so yes. */
        @Override
        public boolean onJsBeforeUnload(WebView view, String url, String message, JsResult result) {
            result.confirm();
            return true;
        }

        /** Scam pages show message after message: after three, they are ignored. */
        private boolean tooMany(WebView view, JsResult result) {
            if (view == webView && ++pageDialogs <= 3) return false;
            result.cancel();
            return true;
        }
    }
}

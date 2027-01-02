package com.familybrowser.tv;

import android.content.res.AssetManager;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;

/** The small page scripts from assets/js, ready to run as "script(arguments)". */
final class Scripts {
    /** A secret name for this run of the app, under which the guard script can be reached. */
    static final String TOKEN = "fb" + Long.toString(new java.security.SecureRandom().nextLong() >>> 1, 36);

    /** The same for the arrows' script (see glide). */
    static final String GLIDE = TOKEN + "go";

    final String probe, sideways, video, signin, account, names, hide, boxes, zoom, zap, jump, glide, next, search, guard, calm;

    /**
     * Google TV only, run before the guard in every frame. Adcash's pop-under library ("aclib", seen 2026-12-15 on
     * CrackStreams' pages, written into each page as about 650 KB of scrambled script, and on StreamEast, loaded from
     * an address no list knows) arms itself with aclib.runPop(...): the next click on the page (StreamEast: on any
     * button) opens an ad, and the click meant for the site is lost ("press OK again"). Here aclib is already taken,
     * by a stand-in that does nothing and can't be replaced: the library can't set itself up, and runPop arms nothing.
     * Old-style JavaScript, like the shared scripts.
     */
    static final String NO_POPUNDERS = "(function(){try{var n=function(){};Object.defineProperty(window,'aclib',{value:"
            + "{runPop:n,runAutoTag:n,runBanner:n,runInPagePush:n,runInterstitial:n,runVideoSlider:n,runNative:n},"
            + "writable:false,configurable:false,enumerable:false});}catch(e){}})();\n";

    /**
     * Google TV only, in every frame: a long press on a link or a picture doesn't pick it up. The engine then began
     * Android's own dragging, for a finger that isn't there: the link's address floated at the top of the screen and no
     * button did anything any more, in the whole TV, till it was restarted. (And no menu of the engine's either.)
     */
    static final String NO_DRAGGING = "(function(){function no(e){e.preventDefault();}"
            + "addEventListener('dragstart',no,true);addEventListener('contextmenu',no,true);})();\n";

    /**
     * Google TV only, on Miruro: its player is a frame hidden inside an element of its own (strmcx-embed, a "shadow
     * root"), where nothing finds it: not the arrows, not play and pause, not full screen. That element gets a stand-in
     * for its hidden part, which puts the frame in the page like any other site's. (A moment later: an element may not
     * have anything in it yet while it's being made.)
     */
    static final String PLAYER_IN_PAGE = "(function(){if(!/(^|\\.)miruro\\.[a-z]+$/.test(location.hostname))return;"
            + "var real=Element.prototype.attachShadow;if(!real)return;Element.prototype.attachShadow=function(){"
            + "if(!/^strmcx-/.test(this.localName))return real.apply(this,arguments);var host=this;"
            + "return {append:function(){var all=[].slice.call(arguments);Promise.resolve().then(function(){"
            + "host.style.display='block';all.forEach(function(e){if(e.tagName==='STYLE')return;"
            + "e.style.cssText='display:block;width:100%;height:100%;border:0;background:#000';host.appendChild(e);});});}};};})();\n";

    Scripts(AssetManager assets) {
        probe = read(assets, "probe");
        sideways = read(assets, "sideways");
        video = read(assets, "video");
        signin = read(assets, "signin");
        account = read(assets, "account");
        names = read(assets, "names");
        hide = read(assets, "hide");
        boxes = read(assets, "boxes");
        zoom = read(assets, "zoom");
        zap = read(assets, "zap");
        jump = read(assets, "jump");
        // One arrow press as one smooth move (glide.js round the shared jump.js and probe.js), set up once per page
        // under a name of this run's own: sending it all with every press would make the page read it again each time.
        glide = "(function(){if(window." + GLIDE + ")return;Object.defineProperty(window,'" + GLIDE + "',{value:"
                + read(assets, "glide") + "(" + jump + "," + probe + ")});})()";
        next = read(assets, "next");
        search = read(assets, "search");
        calm = read(assets, "calm");
        guard = read(assets, "guard").replace("TOKEN", TOKEN);
    }

    private static String read(AssetManager assets, String name) {
        try {
            StringBuilder b = new StringBuilder();
            for (String line : AdBlocker.lines(assets, "js/" + name + ".js")) {
                if (!line.trim().startsWith("//")) b.append(line).append('\n');
            }
            return b.toString().trim();
        } catch (IOException e) {
            return "(function(){})";
        }
    }

    /** Builds "script(arg, arg, ...)"; text arguments are safely quoted. */
    static String call(String script, Object... args) {
        StringBuilder b = new StringBuilder(script).append('(');
        for (int i = 0; i < args.length; i++) {
            if (i > 0) b.append(',');
            Object a = args[i];
            b.append(a instanceof String ? JSONObject.quote((String) a) : String.valueOf(a));
        }
        return b.append(')').toString();
    }

    /** A call to the guard script of the top frame; does nothing if it isn't there. */
    static String guardCall(String call) {
        return "(window." + TOKEN + "?window." + TOKEN + "." + call + ":null)";
    }

    /** Reads the JSON text a script returned; never null. */
    static JSONObject result(String raw) {
        try {
            Object text = new JSONTokener(raw == null ? "null" : raw).nextValue();
            if (text instanceof String) return new JSONObject((String) text);
        } catch (JSONException e) {
            // page was gone or the script could not run
        }
        return new JSONObject();
    }
}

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

    final String probe, sideways, video, signin, account, names, hide, boxes, zoom, zap, jump, next, search, guard;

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
        next = read(assets, "next");
        search = read(assets, "search");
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

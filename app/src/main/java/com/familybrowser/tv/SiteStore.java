package com.familybrowser.tv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Keeps the websites and all settings permanently on the TV. */
final class SiteStore {
    private final SharedPreferences prefs;
    final List<Site> sites = new ArrayList<>();
    final SiteList usual;                   // the usual sites (CrackStreams, FlixTor...), kept on GitHub

    SiteStore(Context context) {
        prefs = context.getSharedPreferences("family_browser", Context.MODE_PRIVATE);
        try {
            JSONArray array = new JSONArray(prefs.getString("sites", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                Site s = new Site(o.getString("name"), o.getString("url"), o.optString("id", null), o.optString("listed", null));
                s.section = o.optString("section", null);
                sites.add(s);
            }
        } catch (JSONException e) {
            // Unreadable data: keep whatever was read so far.
        }
        String builtIn = null;
        try {
            builtIn = String.join("\n", AdBlocker.lines(context.getAssets(), "kbrowser-sites.json"));
        } catch (IOException e) {
            // not in this build: only the list from GitHub counts
        }
        usual = new SiteList(builtIn, prefs.getString("siteListSaved", null));
    }

    /** Writes the list straight to storage (commit, not apply), so it survives the TV being unplugged. */
    @SuppressLint("ApplySharedPref")
    void save() {
        JSONArray array = new JSONArray();
        try {
            for (Site s : sites) {
                JSONObject o = new JSONObject().put("name", s.name).put("url", s.url);
                if (s.id != null) o.put("id", s.id);
                if (s.listed != null) o.put("listed", s.listed);
                if (s.section != null) o.put("section", s.section);
                array.put(o);
            }
        } catch (JSONException e) {
            return; // can't happen with plain text values
        }
        prefs.edit().putString("sites", array.toString()).commit();
    }

    // ------------------------------------------------------------ the usual sites

    /** Brings the tiles up to date with the usual-sites list (see SiteList.settle); saves when anything changed. */
    boolean settle() {
        boolean changed = usual.settle(sites, hidden());
        if (changed) save();
        return changed;
    }

    /** Keeps a list read from GitHub, for the next start. */
    void saveList(String text) {
        prefs.edit().putString("siteListSaved", text).apply();
    }

    Site find(String id) {
        return SiteList.find(sites, id);
    }

    /** The section of My Websites a tile is in: where the viewer put it, else the list's; "" for the viewer's own. */
    String section(Site s) {
        if (s.section != null) return s.section;
        SiteList.Usual u = usual.get(s.id);
        return u == null || u.section == null ? "" : u.section;
    }

    /** The usual sites taken off My Websites (Settings, Hidden websites, brings them back). */
    List<String> hidden() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("hiddenSites", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) {
            // none
        }
        return out;
    }

    void hide(String id) {
        List<String> all = hidden();
        if (!all.contains(id)) all.add(id);
        prefs.edit().putString("hiddenSites", new JSONArray(all).toString()).apply();
    }

    void unhide(String id) {
        List<String> all = hidden();
        all.remove(id);
        prefs.edit().putString("hiddenSites", new JSONArray(all).toString()).apply();
    }

    /** Asked lately whether to follow this move ("Not now", or Back): not again for a day. */
    boolean askedLately(String id, String to) {
        long at = 0;
        try {
            at = new JSONObject(prefs.getString("movesAsked", "{}")).optLong(id + " " + to, 0);
        } catch (JSONException e) {
            // never asked
        }
        return System.currentTimeMillis() - at < 24 * 3600 * 1000L;
    }

    void asked(String id, String to) {
        try {
            JSONObject o = new JSONObject(prefs.getString("movesAsked", "{}"));
            o.put(id + " " + to, System.currentTimeMillis());
            prefs.edit().putString("movesAsked", o.toString()).apply();
        } catch (JSONException e) {
            // asked again tomorrow, no harm
        }
    }

    // ------------------------------------------------------------ settings

    int number(String key, int standard) {
        return prefs.getInt(key, standard);
    }

    boolean on(String key, boolean standard) {
        return prefs.getBoolean(key, standard);
    }

    void set(String key, int value) {
        prefs.edit().putInt(key, value).apply();
    }

    void set(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
    }

    /** CSS selectors of things the viewer removed on a site. */
    List<String> removed(String host) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("removed:" + Hosts.site(host), "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) {
            // none
        }
        return out;
    }

    void addRemoved(String host, String selector) {
        List<String> all = removed(host);
        if (!all.contains(selector)) all.add(selector);
        prefs.edit().putString("removed:" + Hosts.site(host), new JSONArray(all).toString()).apply();
    }

    void clearRemoved(String host) {
        prefs.edit().remove("removed:" + Hosts.site(host)).apply();
    }

    String searchUrl() {
        return number("search", 0) == 0 ? "https://www.google.com/search?q=" : "https://duckduckgo.com/?q=";
    }

    /** Page size in percent for a site (its own choice, or the general one). */
    int zoom(String host) {
        return number("zoom:" + Hosts.site(host), number("zoom", 100));
    }

    boolean desktop(String host) {
        return on("desktop:" + Hosts.site(host), false);
    }

    boolean adsBlocked(String host) {
        return on("block", true) && on("block:" + Hosts.site(host), true);
    }
}

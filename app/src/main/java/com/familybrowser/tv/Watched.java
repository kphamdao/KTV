package com.familybrowser.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * "Continue watching" on My Websites: the pages last watched full screen (one per website, at most
 * four, newest first) and how far each video got, so a film stopped (or a TV switched off) halfway
 * carries on from there. Kept on the TV only.
 */
final class Watched {
    static final class Entry {
        final String url, title;
        double time = -1, length = -1;          // seconds; -1: not known (live, or watched to the end)
        long at;                                // when it was last put on (by the TV's clock)

        Entry(String url, String title) {
            this.url = url;
            this.title = title;
        }

        String host() {
            String h = Uri.parse(url).getHost();
            return h == null ? "" : h;
        }

        /** "38 min left", "1 h 5 min left", or "" when it isn't known. */
        String left() {
            if (time < 0 || length <= 0 || length <= time) return "";
            int minutes = (int) Math.ceil((length - time) / 60);
            return minutes >= 60 ? (minutes / 60) + " h " + (minutes % 60) + " min left" : minutes + " min left";
        }

        /** 0..1 watched, or -1 when it isn't known. */
        float part() {
            return time < 0 || length <= 0 ? -1 : (float) Math.min(1, Math.max(0, time / length));
        }
    }

    private static final int KEEP = 4;
    private final SharedPreferences prefs;

    Watched(Context context) {
        prefs = context.getSharedPreferences("watched", Context.MODE_PRIVATE);
    }

    List<Entry> all() {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry(o.getString("u"), o.optString("t"));
                e.time = o.optDouble("s", -1);
                e.length = o.optDouble("l", -1);
                e.at = o.optLong("w");
                out.add(e);
            }
        } catch (JSONException e) {
            // a damaged list starts again empty
        }
        return out;
    }

    private void save(List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) {
                JSONObject o = new JSONObject().put("u", e.url).put("t", e.title);
                if (e.time >= 0) o.put("s", e.time);
                if (e.length > 0) o.put("l", e.length);
                if (e.at > 0) o.put("w", e.at);
                a.put(o);
            }
        } catch (JSONException e) {
            return;                              // (only for numbers that aren't numbers)
        }
        prefs.edit().putString("list", a.toString()).apply();
    }

    /** A page's video went full screen: first in the row (the same page again keeps how far it got). */
    void note(String url, String title) {
        String host = Uri.parse(url).getHost();
        if (host == null || !url.startsWith("http")) return;
        List<Entry> list = all();
        Entry before = null;
        for (Entry e : list) if (e.url.equals(url)) before = e;
        List<Entry> kept = new ArrayList<>();
        for (Entry e : list) if (!Hosts.sameSite(e.host(), host)) kept.add(e);     // one per website
        String name = title == null || title.trim().isEmpty() ? Hosts.plain(host) : title.trim();
        Entry fresh = new Entry(url, name.length() > 80 ? name.substring(0, 80) : name);
        if (before != null) {
            fresh.time = before.time;
            fresh.length = before.length;
        }
        fresh.at = System.currentTimeMillis();
        kept.add(0, fresh);
        save(kept.size() > KEEP ? kept.subList(0, KEEP) : kept);
    }

    /** How far the page's video got (pages not in the row are ignored). Near the end counts as done. */
    void progress(String url, double time, double length) {
        if (!(time >= 0) || !(length > 0) || Double.isInfinite(length)) return;
        List<Entry> list = all();
        for (Entry e : list) {
            if (!e.url.equals(url)) continue;
            boolean done = time > length - 30;
            e.time = done ? -1 : time;
            e.length = length;
            save(list);
            return;
        }
    }

    /** Where to carry on in this page's video (the same length, so the same video), or -1. */
    double resumeTime(String url, double length) {
        for (Entry e : all()) {
            if (e.url.equals(url) && e.time > 30 && Math.abs(e.length - length) < 5 && e.time < length - 30) return e.time;
        }
        return -1;
    }

    /** A game is over some hours later: nothing to carry on with (its page says "404" by then). live: a site of games only. */
    void dropOver(java.util.function.Predicate<String> live) {
        List<Entry> list = all(), kept = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Entry e : list) if (!live.test(e.host()) || Math.abs(now - e.at) < GAME_MS) kept.add(e);
        if (kept.size() < list.size()) save(kept);
    }

    private static final long GAME_MS = 6 * 3600 * 1000L;

    void remove(String url) {
        List<Entry> list = all();
        List<Entry> kept = new ArrayList<>();
        for (Entry e : list) if (!e.url.equals(url)) kept.add(e);
        save(kept);
    }
}

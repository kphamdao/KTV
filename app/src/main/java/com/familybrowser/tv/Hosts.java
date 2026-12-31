package com.familybrowser.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Pure domain-name logic (no Android code, so it can be tested on a computer). */
final class Hosts {
    private Hosts() {}

    /** "www.news.bbc.co.uk" -> "bbc.co.uk". Good enough for "is this the same website?". */
    static String site(String host) {
        if (host == null) return "";
        String h = host.toLowerCase(Locale.ROOT);
        if (h.matches("[0-9.]+") || h.contains(":")) return h;      // an IP address
        String[] p = h.split("\\.");
        int n = p.length;
        if (n <= 2) return h;
        boolean twoPart = p[n - 1].length() == 2
                && Arrays.asList("co", "com", "org", "net", "gov", "ac", "edu", "gob", "or", "ne", "go").contains(p[n - 2]);
        int keep = twoPart ? 3 : 2;
        StringBuilder b = new StringBuilder();
        for (int i = n - keep; i < n; i++) b.append(i == n - keep ? "" : ".").append(p[i]);
        return b.toString();
    }

    /** The site's name without its ending: "crackstreams" for crackstreams.mx and www.crackstreams.sc. */
    static String label(String host) {
        String s = site(host);
        int dot = s.indexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }

    /**
     * A page's title as the TV shows it (Continue watching, the bar, the system's "now playing"): without the site's
     * own name ("The Remarried Empress Episode 1 | kisskh") or "Watch ... Online Free" around it. Never empty when
     * the title isn't. The same rules as the Apple TV's Hosts.title.
     */
    static String title(String raw, String host) {
        String whole = raw == null ? "" : raw.trim();
        String site = site(host);
        if (whole.isEmpty() || site.matches("[0-9.]*")) return whole;
        String name = squash(site.split("\\.")[0]);
        if (name.length() < 3) return whole;
        // "Watch Real Zaragoza vs. Barcelona for free on ppv.st": the site named at the end, with no mark before it
        String bare = whole.replaceFirst("(?i)\\s+(?:(?:for\\s+)?free\\s+)?(?:on|at)\\s+(?:www\\.)?"
                + java.util.regex.Pattern.quote(site.split("\\.")[0]) + "(?:\\.[a-z]{2,})+$", "");
        if (!bare.isEmpty()) whole = bare;
        List<String> kept = new ArrayList<>();
        for (String part : whole.split(" \\| | - | \u2013 | \u2014 | \u00b7 ")) {
            String p = part.trim();
            // (and search-engine bait like CrackStreams' "Reddit NFLStreams", "NCAABStreams Reddit")
            if (!p.isEmpty() && !squash(p).contains(name) && !p.matches("(?i)reddit\\b.*|(free\\s+)?[a-z]{2,8}\\s?streams?(\\s+(reddit|free|live|hd))*"))
                kept.add(p.replaceFirst("(?i)(?<=\\S)\\s+live\\s+streams?$", ""));
        }
        String t = kept.isEmpty() ? whole : String.join(" - ", kept);
        t = t.replaceFirst("(?i)^watch\\s+", "").replaceFirst("(?i)\\s+(online(\\s+free)?|free\\s+online|for\\s+free)$", "")
                .replaceFirst("(?i)^(all\\s+)?episodes\\s+of\\s+", "");      // FlixTor: "Watch all Episodes of ..."
        return t.isEmpty() ? whole : t;
    }

    private static final java.util.regex.Pattern EPISODE_IN_ADDRESS = java.util.regex.Pattern.compile(
            "(?i)/season/(\\d{1,2})/episode/(\\d{1,4})|[?&]season=(\\d{1,2})&(?:.*&)?episode=(\\d{1,4})|/watch/[^?]*\\?(?:.*&)?ep=(\\d{1,4})\\b");
    private static final java.util.regex.Pattern EPISODE_IN_NAME = java.util.regex.Pattern.compile(
            "(?i)\\b(episode|ep\\.?\\s*\\d|s\\d{1,2}\\s*e\\d{1,4})");

    /**
     * A page's name as KTV shows it (Continue watching, the video's top bar): its title cleaned, and when the
     * address says which episode but the title doesn't (FlixTor names every episode page after the show), the
     * episode added: "Wentworth: Halfway Home \u00b7 S1 E2".
     */
    static String name(String raw, String host, String url) {
        String t = title(raw, host);
        if (url == null || t.isEmpty() || EPISODE_IN_NAME.matcher(t).find()) return t;
        java.util.regex.Matcher m = EPISODE_IN_ADDRESS.matcher(url);
        if (!m.find()) return t;
        if (m.group(5) != null) return t + " \u00b7 Episode " + Integer.parseInt(m.group(5));       // Miruro: "/watch/.../name?ep=3"
        String season = m.group(1) != null ? m.group(1) : m.group(3), episode = m.group(1) != null ? m.group(2) : m.group(4);
        return t + " \u00b7 S" + Integer.parseInt(season) + " E" + Integer.parseInt(episode);
    }

    private static final java.util.regex.Pattern EPISODE_OF = java.util.regex.Pattern.compile(
            "(?i)^(https?://[^?#]*?)(?:/season/\\d+/episode/\\d+|[/-](?:episode|ep)[-/]?\\d+|[/-]s\\d{1,2}[-.]?e\\d{1,4})(?:[^\\d?#][^?#]*)?(?:[?#].*)?$");

    /** The show an episode's page is of (the address without the episode), or null when the address names no episode. */
    static String show(String url) {
        if (url == null) return null;
        java.util.regex.Matcher m = EPISODE_OF.matcher(url);
        if (m.matches()) return m.group(1).toLowerCase(Locale.ROOT);
        return EPISODE_IN_ADDRESS.matcher(url).find() ? url.replaceFirst("[?#].*", "").toLowerCase(Locale.ROOT) : null;
    }

    /** Lowercase letters and digits only: "Kiss-KH" -> "kisskh". */
    private static String squash(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static boolean sameSite(String a, String b) {
        return a != null && b != null && site(a).equals(site(b));
    }

    /** Host without a leading "www." or "m.", for matching saved sign-ins. */
    static String plain(String host) {
        if (host == null) return "";
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("www.")) return h.substring(4);
        if (h.startsWith("m.") && h.indexOf('.', 2) > 0) return h.substring(2);
        return h;
    }

    /** 64-bit FNV-1a hash: the block lists are kept as sorted numbers, which need 10x less memory. */
    static long hash(String s, int from) {
        long h = 0xcbf29ce484222325L;
        for (int i = from; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    /** True if the host, or any domain it belongs to, is in the sorted list. */
    static boolean listed(long[] list, String host) {
        if (list == null || host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        for (int from = 0; ; ) {
            int dot = h.indexOf('.', from);
            if (dot < 0) return false;                    // the bare ending ("com") never counts
            if (Arrays.binarySearch(list, hash(h, from)) >= 0) return true;
            from = dot + 1;
        }
    }
}

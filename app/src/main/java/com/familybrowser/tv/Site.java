package com.familybrowser.tv;

import android.net.Uri;

import java.util.Locale;

/** One website tile: a name and a web address. */
final class Site {
    String name;
    String url;
    String id;          // one of the usual sites (SiteList), or null for one added on this TV
    String listed;      // the list's address for it when the tile last agreed with the list (null: never)
    String section;     // the section of My Websites the viewer put it in ("": their own), or null: the list's

    Site(String name, String url) {
        this(name, url, null, null);
    }

    Site(String name, String url, String id, String listed) {
        this.name = name;
        this.url = url;
        this.id = id;
        this.listed = listed;
    }

    String host() {
        String host = Uri.parse(url).getHost();
        return host == null ? "" : host.toLowerCase(Locale.ROOT);
    }

    /** The part shown under the name, e.g. "bbc.com". */
    String domain() {
        String host = host();
        if (host.isEmpty()) return url;
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    /**
     * Tidies up a typed web address and adds https:// when it is missing.
     * Returns null when the text can't be a web address.
     */
    static String cleanAddress(String typed) {
        String text = typed.trim().replaceAll("\\s+", "");
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://")) {
            text = "https://" + text.substring(8);
        } else if (lower.startsWith("http://")) {
            text = "http://" + text.substring(7);
        } else if (text.contains("://")) {
            return null;                        // ftp://, intent:// and so on
        } else {
            text = "https://" + text;
        }
        String host = Uri.parse(text).getHost();
        if (host == null || !host.contains(".") || host.startsWith(".") || host.endsWith(".")) {
            return null;
        }
        return text;
    }

    /** What to open for text typed in the search box: an address, or a web search. */
    static String addressOrSearch(String typed, String searchUrl) {
        String text = typed.trim();
        if (!text.contains(" ")) {
            String address = cleanAddress(text);
            if (address != null) return address;
        }
        return searchUrl + Uri.encode(text);
    }
}

package com.familybrowser.tv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The app's own downloads (the usual sites' list, the update file, site icons; pages load in the web view): following
 * forwards (also http to https), never more than a limit. Call off the main thread. No Android code.
 */
final class Net {
    private Net() {}

    static final class Response {
        String url;
        byte[] body;
        String type;                   // the Content-Type the server gave, or null
    }

    static Response get(String url, int limit) throws IOException {
        return get(url, limit, null);
    }

    /** As above, with request headers of the caller's own (a page's Referer, Origin, browser name and cookies). */
    static Response get(String url, int limit, java.util.Map<String, String> headers) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            URL u = new URL(url);
            if (!u.getProtocol().startsWith("http")) throw new IOException("not a web address");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36");
            if (headers != null) for (java.util.Map.Entry<String, String> h : headers.entrySet()) {
                if (h.getValue() != null && !h.getValue().isEmpty()) c.setRequestProperty(h.getKey(), h.getValue());
            }
            try {
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(u, c.getHeaderField("Location")).toString();
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = in.read(buffer)) > 0 && out.size() < limit; ) out.write(buffer, 0, n);
                }
                Response r = new Response();
                r.url = url;
                r.body = out.toByteArray();
                r.type = c.getContentType();
                return r;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("too many redirects");
    }


    /** A small text file, or null if it can't be had (no network, not found, too many forwards). */
    static String text(String url, int limit) {
        try {
            return new String(get(url, limit).body, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}

package com.familybrowser.tv;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;

/**
 * StreamEast hides its games in pictures (found on the Apple TV, 2026-12-06): each piece of the stream is a PNG on
 * TikTok's picture servers whose pixels hold "TIKTIKPX", a length, and the real piece of video (MPEG-TS), gzipped.
 * Only the site's own web player unwraps them (in the page, which plays fine in this app's web view); a native player
 * given the playlist, like the TV player here (Android's MediaPlayer), can't.
 *
 * So for such a stream the TV player is given this little server on the TV itself (127.0.0.1, this app only): it
 * fetches the playlist and the pieces as the page's player would (the page's address, the browser's name, its
 * cookies) and hands the player the pieces unwrapped. Any other stream is played straight from its server. The same
 * rule as the Apple TV's StreamUnwrap.swift. No Android code here, so it can be tested on a computer.
 */
final class StreamUnwrap {
    /** The cookies a request to this address should carry (the web view's), or null. */
    interface Cookies {
        String of(String url);
    }

    private static final StreamUnwrap SHARED = new StreamUnwrap();

    static StreamUnwrap get() {
        return SHARED;
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "unwrap");
        t.setDaemon(true);
        return t;
    });
    private ServerSocket server;
    private int lastPort;                              // started again on the same one: the addresses the player has stay good
    private volatile Map<String, String> headers = Collections.emptyMap();
    private volatile Cookies cookies = url -> null;

    private StreamUnwrap() {}

    // ------------------------------------------------------------ is it made of pictures?

    /**
     * Is this stream made of pictures? Then the address to give the player instead (this server's), else null: play the
     * stream as it is (also when the check fails or takes over three seconds). Call off the main thread.
     */
    String check(String stream, Map<String, String> pageHeaders, Cookies pageCookies) {
        if (stream == null || !path(stream).toLowerCase(Locale.ROOT).endsWith(".m3u8")) return null;
        Future<String> job = pool.submit(() -> {
            if (!picturesIn(stream, pageHeaders, pageCookies, 0)) return null;
            int port = start(pageHeaders, pageCookies);
            return port == 0 ? null : local(port, "list", stream);
        });
        try {
            return job.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            job.cancel(true);
            return null;
        }
    }

    /** The playlist, or its first quality's: are its pieces pictures (by their addresses)? */
    private boolean picturesIn(String list, Map<String, String> h, Cookies c, int depth) throws IOException {
        String text = new String(Net.get(list, 300_000, withCookies(list, h, c)).body, StandardCharsets.UTF_8);
        if (!text.startsWith("#EXTM3U")) return false;
        String first = null;
        for (String line : text.split("\\r?\\n")) {
            line = line.trim();
            if (!line.isEmpty() && !line.startsWith("#")) {
                first = line;
                break;
            }
        }
        if (first == null) return false;
        String next = resolve(list, first);
        if (next == null) return false;
        if (text.contains("#EXT-X-STREAM-INF")) return depth < 2 && picturesIn(next, h, c, depth + 1);
        return looksLikeAPicture(next);
    }

    /** TikTok's picture addresses end "~tplv-...image"; others might be plain picture files. */
    static boolean looksLikeAPicture(String url) {
        String p = path(url).toLowerCase(Locale.ROOT);
        if (p.contains("~tplv-") || p.endsWith(".image")) return true;
        int dot = p.lastIndexOf('.');
        String ext = dot < 0 ? "" : p.substring(dot + 1);
        return ext.equals("png") || ext.equals("jpg") || ext.equals("jpeg") || ext.equals("gif") || ext.equals("webp")
                || ext.equals("bmp") || ext.equals("ico");
    }

    private static String path(String url) {
        try {
            String p = new URI(url).getPath();
            return p == null ? "" : p;
        } catch (Exception e) {
            return "";
        }
    }

    private static String resolve(String base, String relative) {
        try {
            return new URI(base).resolve(relative.replace(" ", "%20")).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, String> withCookies(String url, Map<String, String> h, Cookies c) {
        Map<String, String> out = new HashMap<>(h);
        String cookie = c.of(url);
        if (cookie != null && !cookie.isEmpty() && !out.containsKey("Cookie")) out.put("Cookie", cookie);
        return out;
    }

    private static String local(int port, String what, String url) {
        try {
            return "http://127.0.0.1:" + port + "/" + what + "?u=" + URLEncoder.encode(url, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return url;                                // (UTF-8 is always there)
        }
    }

    // ------------------------------------------------------------ the server

    /** The server's port, started if it isn't running (on the same port as before when it can); 0 if it won't start. */
    private synchronized int start(Map<String, String> pageHeaders, Cookies pageCookies) {
        headers = pageHeaders;
        cookies = pageCookies;
        if (server != null && !server.isClosed()) return server.getLocalPort();
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                server = new ServerSocket(lastPort, 16, InetAddress.getByName("127.0.0.1"));       // this TV only
                lastPort = server.getLocalPort();
                ServerSocket mine = server;
                Thread t = new Thread(() -> accept(mine), "unwrap-server");
                t.setDaemon(true);
                t.start();
                return lastPort;
            } catch (IOException e) {
                lastPort = 0;                          // that port is taken: any other next
            }
        }
        return 0;
    }

    /** The server again if it went (Android can close a backgrounded app's sockets), on the same port. */
    void keepUp() {
        if (lastPort != 0) start(headers, cookies);
    }

    private void accept(ServerSocket mine) {
        while (!mine.isClosed()) {
            try {
                Socket s = mine.accept();
                pool.execute(() -> serve(s));
            } catch (IOException e) {
                break;
            }
        }
    }

    private void serve(Socket s) {
        try (Socket socket = s) {
            socket.setSoTimeout(15000);
            String head = readHead(socket.getInputStream());
            if (head == null) return;
            String[] line = head.split("\\r\\n")[0].split(" ");
            if (line.length < 2 || !(line[0].equals("GET") || line[0].equals("HEAD"))) {
                send(socket.getOutputStream(), 400, "text/plain", new byte[0], false);
                return;
            }
            answer(socket.getOutputStream(), line[0].equals("HEAD"), line[1]);
        } catch (IOException | RuntimeException e) {
            // the player went away: nothing to say
        }
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        int match = 0;
        for (int b; (b = in.read()) >= 0; ) {
            got.write(b);
            match = b == "\r\n\r\n".charAt(match) ? match + 1 : (b == '\r' ? 1 : 0);
            if (match == 4) return got.toString("ISO-8859-1");
            if (got.size() > 65536) return null;
        }
        return null;
    }

    /** "GET /list?u=..." (a playlist, its addresses pointed back here) or "GET /piece?u=..." (a piece, unwrapped). */
    private void answer(OutputStream out, boolean headOnly, String target) throws IOException {
        int q = target.indexOf('?');
        String what = q < 0 ? target : target.substring(0, q), url = null;
        if (q >= 0) {
            Matcher m = Pattern.compile("(?:^|&)u=([^&]*)").matcher(target.substring(q + 1));
            if (m.find()) url = URLDecoder.decode(m.group(1), "UTF-8");
        }
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            send(out, 400, "text/plain", "bad request".getBytes(StandardCharsets.UTF_8), headOnly);
            return;
        }
        Map<String, String> h = withCookies(url, headers, cookies);
        try {
            if (what.equals("/list")) {
                Net.Response r = Net.get(url, 500_000, h);
                String text = new String(r.body, StandardCharsets.UTF_8);
                if (!text.startsWith("#EXTM3U")) {
                    send(out, 502, "text/plain", new byte[0], headOnly);
                    return;
                }
                send(out, 200, "application/vnd.apple.mpegurl", pointedHere(text, r.url, lastPort).getBytes(StandardCharsets.UTF_8), headOnly);
            } else if (what.equals("/piece")) {
                Net.Response r = Net.get(url, 24_000_000, h);
                byte[] video = unwrap(r.body);
                if (video != null) send(out, 200, "video/mp2t", video, headOnly);
                else send(out, 200, r.type == null ? "application/octet-stream" : r.type, r.body, headOnly);   // not a picture: as it came
            } else {
                send(out, 404, "text/plain", new byte[0], headOnly);
            }
        } catch (IOException e) {
            send(out, 502, "text/plain", new byte[0], headOnly);
        }
    }

    private static void send(OutputStream out, int status, String type, byte[] body, boolean headOnly) throws IOException {
        String reason = status == 200 ? "OK" : status == 400 ? "Bad Request" : status == 404 ? "Not Found" : "Bad Gateway";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly) out.write(body);
        out.flush();
    }

    // ------------------------------------------------------------ the playlist

    private static final Pattern URI_ATTRIBUTE = Pattern.compile("URI=\"([^\"]*)\"");

    /**
     * The playlist with its addresses made whole and pointed back here: other playlists to /list, pieces to /piece.
     * (Keys stay with their own servers.)
     */
    static String pointedHere(String text, String base, int port) {
        if (port == 0) return text;
        boolean nextIsList = false;
        StringBuilder out = new StringBuilder();
        String[] lines = text.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i], line = raw.trim();
            String result = raw;
            if (line.isEmpty()) {
                // kept as it is
            } else if (line.startsWith("#")) {
                if (line.startsWith("#EXT-X-STREAM-INF")) nextIsList = true;
                String what = line.startsWith("#EXT-X-MEDIA:") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF") ? "list"
                        : line.startsWith("#EXT-X-MAP") ? "piece"
                        : line.startsWith("#EXT-X-KEY") || line.startsWith("#EXT-X-SESSION-KEY") ? "" : null;
                Matcher m = what == null ? null : URI_ATTRIBUTE.matcher(line);
                if (m != null && m.find()) {
                    String whole = resolve(base, m.group(1));
                    if (whole != null) {
                        String to = what.isEmpty() ? whole : local(port, what, whole);
                        result = line.substring(0, m.start()) + "URI=\"" + to + "\"" + line.substring(m.end());
                    }
                }
            } else {
                String whole = resolve(base, line);
                if (whole != null) {
                    String what = nextIsList || path(whole).toLowerCase(Locale.ROOT).endsWith(".m3u8") ? "list" : "piece";
                    nextIsList = false;
                    result = local(port, what, whole);
                }
            }
            out.append(result);
            if (i < lines.length - 1) out.append('\n');
        }
        return out.toString();
    }

    // ------------------------------------------------------------ unwrapping

    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] LABEL = "TIKTIKPX".getBytes(StandardCharsets.US_ASCII);

    /**
     * A piece hidden in a picture: the PNG's pixels are "TIKTIKPX", a 4-byte length, then the piece gzipped (or as it
     * is). Null if it isn't one.
     */
    static byte[] unwrap(byte[] png) {
        try {
            return unwrapOrThrow(png);
        } catch (IOException | DataFormatException | RuntimeException e) {
            return null;
        }
    }

    private static int u32(byte[] b, int i) {
        return (b[i] & 255) << 24 | (b[i + 1] & 255) << 16 | (b[i + 2] & 255) << 8 | (b[i + 3] & 255);
    }

    private static byte[] unwrapOrThrow(byte[] png) throws IOException, DataFormatException {
        if (png == null || png.length <= 64) return null;
        for (int i = 0; i < PNG.length; i++) if (png[i] != PNG[i]) return null;
        int at = 8, width = 0, height = 0, perPixel = 0;
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        while (at + 12 <= png.length) {
            int length = u32(png, at), body = at + 8;
            String kind = new String(png, at + 4, 4, StandardCharsets.US_ASCII);
            if (length < 0 || body + length > png.length) return null;
            if (kind.equals("IHDR") && length >= 13) {
                width = u32(png, body);
                height = u32(png, body + 4);
                if (png[body + 8] != 8 || png[body + 12] != 0) return null;             // 8 bits, not interlaced
                switch (png[body + 9]) {
                    case 2: perPixel = 3; break;
                    case 6: perPixel = 4; break;
                    case 0: perPixel = 1; break;
                    default: return null;
                }
            } else if (kind.equals("IDAT")) {
                packed.write(png, body, length);
            } else if (kind.equals("IEND")) {
                break;
            }
            at = body + length + 4;
        }
        if (width <= 0 || height <= 0 || perPixel == 0 || (long) width * height >= 40_000_000L || packed.size() <= 6) return null;
        int stride = width * perPixel, size = height * (stride + 1);
        byte[] rows = new byte[size];
        Inflater z = new Inflater();
        try {
            z.setInput(packed.toByteArray());
            int got = 0;
            while (got < size && !z.finished()) {
                int n = z.inflate(rows, got, size - got);
                if (n == 0 && (z.needsInput() || z.needsDictionary())) break;
                got += n;
            }
            if (got != size) return null;
        } finally {
            z.end();
        }
        byte[] pixels = new byte[height * stride];
        for (int y = 0; y < height; y++) {
            int filter = rows[y * (stride + 1)], from = y * (stride + 1) + 1, to = y * stride;
            for (int i = 0; i < stride; i++) {
                int a = i >= perPixel ? pixels[to + i - perPixel] & 255 : 0;
                int b = y > 0 ? pixels[to - stride + i] & 255 : 0;
                int c = i >= perPixel && y > 0 ? pixels[to - stride + i - perPixel] & 255 : 0;
                int x = rows[from + i] & 255, v;
                switch (filter) {
                    case 1: v = x + a; break;
                    case 2: v = x + b; break;
                    case 3: v = x + (a + b) / 2; break;
                    case 4: {
                        int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
                        v = x + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c);
                        break;
                    }
                    default: v = x;
                }
                pixels[to + i] = (byte) v;
            }
        }
        if (pixels.length <= 12) return null;
        for (int i = 0; i < LABEL.length; i++) if (pixels[i] != LABEL[i]) return null;
        long inside = (long) u32(pixels, 8) & 0xFFFFFFFFL;
        if (inside <= 0 || 12 + inside > pixels.length) return null;
        byte[] piece = new byte[(int) inside];
        System.arraycopy(pixels, 12, piece, 0, (int) inside);
        if (piece.length > 18 && piece[0] == 0x1F && (piece[1] & 255) == 0x8B) {
            try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(piece))) {
                ByteArrayOutputStream video = new ByteArrayOutputStream(piece.length * 2);
                byte[] buf = new byte[65536];
                for (int n; (n = gz.read(buf)) > 0; ) {
                    video.write(buf, 0, n);
                    if (video.size() > 200_000_000) return null;
                }
                return video.toByteArray();
            }
        }
        return piece;                                  // not gzipped
    }
}

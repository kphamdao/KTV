package com.familybrowser.tv;

import android.net.Uri;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Notices the video stream a page loads, so the TV player can play it without the page.
 * look() is called from WebView's background threads.
 */
final class Streams {
    static final class Stream {
        Uri uri;
        boolean playlist;                  // HLS (.m3u8), otherwise one video file
        final Map<String, String> headers = new HashMap<>();
        private long seen;
    }

    private Stream best;
    private Stream earlier;                 // the last address's, kept for a video that's still playing

    synchronized void clear() {
        best = null;
        earlier = null;
    }

    synchronized Stream best() {
        return best;
    }

    /**
     * The page changed its address by script, without loading a new page (kisskh, from one show to the next): a stream
     * last seen before then belongs to the last show and must not be played for this one (the Apple TV's 1.9.8). What
     * came in the last few seconds is the new address's, and stays. The old one is set aside, not thrown away: a site
     * whose player keeps playing while its address changes still has it (see earlier()).
     */
    synchronized void addressChanged() {
        if (best != null && SystemClock.uptimeMillis() - best.seen > 3000) {
            earlier = best;
            best = null;
        }
    }

    /** The stream set aside by the last address change; only for a video still playing in the page. */
    synchronized Stream earlier() {
        return earlier;
    }

    /** Ad layers were just taken away: a single clip seen before may have been an ad's video (playlists stay). */
    synchronized void forgetClips() {
        if (best != null && !best.playlist) best = null;
        if (earlier != null && !earlier.playlist) earlier = null;
    }

    synchronized void look(Uri uri, Map<String, String> requestHeaders) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        boolean playlist = path.endsWith(".m3u8");
        if (!playlist && !path.endsWith(".mp4") && !path.endsWith(".webm") && !path.endsWith(".mkv") && !path.endsWith(".mov")) return;
        long now = SystemClock.uptimeMillis();
        if (best != null) {
            if (best.playlist && !playlist) return;                      // a playlist is better than a clip
            // The first playlist lists all qualities; those that follow right after it are its parts.
            if (best.playlist && now - best.seen < 20000) {
                best.seen = now;
                return;
            }
        }
        Stream s = new Stream();
        s.uri = uri;
        s.playlist = playlist;
        s.seen = now;
        if (requestHeaders != null) {
            for (String name : new String[]{"Referer", "Origin", "User-Agent"}) {
                String v = requestHeaders.get(name);
                if (v != null) s.headers.put(name, v);
            }
        }
        best = s;
    }
}

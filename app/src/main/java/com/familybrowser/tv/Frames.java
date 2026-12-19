package com.familybrowser.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Pictures for Continue watching: a moment of each video, drawn by the page from its own video while it plays, so the
 * row shows the show where it got to (as YouTube and Netflix do), not only the website's logo. One small JPEG per page
 * in the row, kept on the TV only, in the app's own files; a page that leaves the row takes its picture with it.
 *
 * Why from the page: the TV shows a playing video on a layer of its own, which a copy of the app's window doesn't
 * include (on a Google TV Streamer the copy came out empty, 2026-12-15). The page can draw its video when the video is
 * its own (kisskh, FlixTor); a video inside another site's frame (CrackStreams', StreamEast's players) can't be
 * reached that way, and keeps the website's logo.
 */
final class Frames {
    static final int W = 480, H = 270;              // a quarter of the TV's picture each way: enough for a card
    private final File dir;
    private final Map<String, Bitmap> pictures = new HashMap<>();     // page address -> its picture
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int version;                            // changes with every picture kept, loaded or forgotten

    /**
     * Run in the page: the biggest video that has a picture (a playing one first), drawn into 480x270 (cut to fill,
     * like the card), as a JPEG "data:" address; "" if there's none, or the browser won't let the page read it (a
     * video from another site that doesn't allow it). Old-style JavaScript.
     */
    static final String PAGE_PICTURE = "(function(){try{var vs=document.getElementsByTagName('video'),best=null,score=0;"
            + "for(var i=0;i<vs.length;i++){var v=vs[i];if(v.readyState<2||!v.videoWidth)continue;"
            + "var s=v.videoWidth*v.videoHeight*(v.paused?1:4);if(s>score){score=s;best=v;}}if(!best)return '';"
            + "var W=" + W + ",H=" + H + ",c=document.createElement('canvas');c.width=W;c.height=H;"
            + "var vw=best.videoWidth,vh=best.videoHeight,k=Math.max(W/vw,H/vh),sw=W/k,sh=H/k;"
            + "c.getContext('2d').drawImage(best,(vw-sw)/2,(vh-sh)/2,sw,sh,0,0,W,H);"
            + "return c.toDataURL('image/jpeg',0.82);}catch(e){return '';}})()";

    Frames(Context c) {
        dir = new File(c.getFilesDir(), "frames");
    }

    Bitmap get(String url) {
        return pictures.get(url);
    }

    int version() {
        return version;
    }

    /** Reads these pages' pictures from the TV's storage (in the background), then `done` (if any came). */
    void load(List<String> urls, Runnable done) {
        worker.execute(() -> {
            Map<String, Bitmap> read = new HashMap<>();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            for (String url : urls) {
                File f = file(url);
                Bitmap b = f.isFile() ? BitmapFactory.decodeFile(f.getPath(), o) : null;
                if (b != null) read.put(url, b);
            }
            if (read.isEmpty()) return;
            main.post(() -> {
                for (Map.Entry<String, Bitmap> e : read.entrySet()) if (!pictures.containsKey(e.getKey())) pictures.put(e.getKey(), e.getValue());
                version++;
                done.run();
            });
        });
    }

    /**
     * A moment of the video on this page, copied from the screen. Kept (and `kept` told true) unless it is a picture
     * not worth showing: nearly black (between scenes, a stream starting) or all one colour (a loading screen).
     */
    void offer(String url, Bitmap shot, Consumer<Boolean> kept) {
        worker.execute(() -> keep(url, shot, kept));
    }

    /** The same, from what PAGE_PICTURE answered (a JPEG "data:" address). */
    void offer(String url, String dataAddress, Consumer<Boolean> kept) {
        worker.execute(() -> {
            Bitmap shot = null;
            int comma = dataAddress == null ? -1 : dataAddress.indexOf(',');
            if (comma > 0 && dataAddress.startsWith("data:image/")) {
                try {
                    byte[] bytes = android.util.Base64.decode(dataAddress.substring(comma + 1), android.util.Base64.DEFAULT);
                    shot = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                } catch (IllegalArgumentException e) {
                    shot = null;
                }
            }
            if (shot == null || shot.getWidth() < 16 || shot.getHeight() < 9) {
                main.post(() -> kept.accept(false));
                return;
            }
            keep(url, shot, kept);
        });
    }

    /** On the worker. */
    private void keep(String url, Bitmap shot, Consumer<Boolean> kept) {
        {
            boolean good = worthShowing(shot);
            if (good) write(url, shot);
            main.post(() -> {
                if (good) {
                    pictures.put(url, shot);
                    version++;
                }
                kept.accept(good);
            });
        }
    }

    /** Only these pages are in Continue watching now: the others' pictures go. */
    void keepOnly(Collection<String> urls) {
        Set<String> names = new HashSet<>();
        for (String u : urls) names.add(name(u));
        if (pictures.keySet().retainAll(urls)) version++;
        worker.execute(() -> {
            File[] all = dir.listFiles();
            if (all != null) for (File f : all) if (!names.contains(f.getName())) f.delete();
        });
    }

    static boolean worthShowing(Bitmap b) {
        int n = 0;
        double sum = 0, squares = 0;
        for (int y = 0; y < 18; y++) {
            for (int x = 0; x < 32; x++) {
                int p = b.getPixel((x * 2 + 1) * b.getWidth() / 64, (y * 2 + 1) * b.getHeight() / 36);
                double l = 0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p);
                sum += l;
                squares += l * l;
                n++;
            }
        }
        double mean = sum / n, spread = Math.sqrt(Math.max(0, squares / n - mean * mean));
        return mean > 18 && spread > 10;
    }

    private void write(String url, Bitmap b) {
        dir.mkdirs();
        File f = file(url), part = new File(dir, f.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            b.compress(Bitmap.CompressFormat.JPEG, 82, out);
        } catch (Exception e) {
            part.delete();
            return;
        }
        if (!part.renameTo(f)) part.delete();
    }

    private File file(String url) {
        return new File(dir, name(url));
    }

    private static String name(String url) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(url.getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 10; i++) s.append(String.format(java.util.Locale.ROOT, "%02x", h[i]));
            return s + ".jpg";
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode()) + ".jpg";
        }
    }
}

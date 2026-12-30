package com.familybrowser.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The little pictures on the tiles. They come straight from each website
 * (no other service is told which sites are used) and are kept on the TV.
 */
final class Icons {
    interface Listener {
        void onIcon(String host);
    }

    private static final int MAX = 192;                       // saved size in pixels
    private static final Pattern LINK = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([a-z]+)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", Pattern.CASE_INSENSITIVE);

    private final File folder;
    private final Listener listener;
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> memory = new LruCache<>(Device.small ? 20 : 60);
    private final Set<String> tried = new HashSet<>();        // once per app start is enough
    private final Set<String> none = java.util.concurrent.ConcurrentHashMap.newKeySet();   // hosts without a kept picture

    Icons(Context context, Listener listener) {
        this.listener = listener;
        folder = new File(context.getFilesDir(), "icons");
        folder.mkdirs();
    }

    /** Lets go of the pictures kept in memory (they're read again from storage when needed). */
    void trim() {
        memory.evictAll();
    }

    /** The saved picture for a site, or null. */
    Bitmap get(String host) {
        Bitmap b = memory.get(host);
        if (b == null) {
            if (none.contains(host)) return null;            // (looked already: nothing kept for it yet)
            File f = file(host);
            if (f.exists()) b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) memory.put(host, b);
            else none.add(host);
        }
        return b;
    }

    /** Looks for a picture in the background if there is no good one yet. */
    void fetch(String url, String host) {
        Bitmap have = get(host);
        if (host.isEmpty() || (have != null && have.getWidth() >= 96) || !tried.add(host)) return;
        worker.execute(() -> {
            Bitmap best = null;
            for (String candidate : candidates(url)) {
                best = larger(best, download(candidate));
                if (best != null && best.getWidth() >= 120) break;
            }
            if (best != null) keep(host, best);
        });
    }

    /** A picture the page itself reported while it was open. */
    void offer(String host, Bitmap icon) {
        if (icon != null && !host.isEmpty()) worker.execute(() -> keep(host, icon));
    }

    void offer(String host, String iconUrl) {
        Bitmap have = get(host);
        if (host.isEmpty() || (have != null && have.getWidth() >= 120)) return;
        worker.execute(() -> {
            Bitmap b = download(iconUrl);
            if (b != null) keep(host, b);
        });
    }

    private void keep(String host, Bitmap icon) {
        Bitmap scaled = icon;
        int size = Math.max(icon.getWidth(), icon.getHeight());
        if (size < 16) return;
        if (size > MAX) {
            scaled = Bitmap.createScaledBitmap(icon, Math.max(1, icon.getWidth() * MAX / size),
                    Math.max(1, icon.getHeight() * MAX / size), true);
        }
        Bitmap old = get(host);
        if (old != null && old.getWidth() >= scaled.getWidth()) return;
        File temp = new File(folder, "t" + Thread.currentThread().getId());
        try (FileOutputStream out = new FileOutputStream(temp)) {
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            return;
        }
        if (!temp.renameTo(file(host))) return;
        memory.put(host, scaled);
        none.remove(host);
        main.post(() -> listener.onIcon(host));
    }

    private File file(String host) {
        return new File(folder, host.replaceAll("[^a-z0-9.-]", "_") + ".png");
    }

    private static Bitmap larger(Bitmap a, Bitmap b) {
        if (a == null) return b;
        return b != null && b.getWidth() > a.getWidth() ? b : a;
    }

    // ------------------------------------------------------------ finding and downloading

    /** Addresses to try, best first. */
    private static List<String> candidates(String pageUrl) {
        List<String> touch = new ArrayList<>(), large = new ArrayList<>(), small = new ArrayList<>(), out = new ArrayList<>();
        String base = pageUrl, manifest = null;
        try {
            Net.Response r = Net.get(pageUrl, 400_000);
            base = r.url;
            Matcher links = LINK.matcher(new String(r.body, "UTF-8"));
            while (links.find()) {
                String rel = "", href = "", sizes = "", type = "";
                Matcher a = ATTR.matcher(links.group());
                while (a.find()) {
                    String name = a.group(1).toLowerCase(Locale.ROOT);
                    String value = a.group(2).replaceAll("^[\"']|[\"']$", "").replace("&amp;", "&");
                    if (name.equals("rel")) rel = value.toLowerCase(Locale.ROOT);
                    if (name.equals("href")) href = value;
                    if (name.equals("sizes")) sizes = value;
                    if (name.equals("type")) type = value;
                }
                if (href.isEmpty() || href.startsWith("data:")) continue;
                String full = new URL(new URL(base), href).toString();
                if (rel.contains("manifest")) manifest = full;
                if (!rel.contains("icon") || rel.contains("mask") || type.contains("svg") || full.contains(".svg")) continue;
                if (rel.contains("apple-touch")) touch.add(full);
                else if (sizes.matches("(9[6-9]|1\\d\\d|[2-9]\\d\\d).*")) large.add(full);
                else small.add(full);
            }
        } catch (IOException | RuntimeException e) {
            // Site unreachable or odd HTML: the standard places below may still work.
        }
        out.addAll(touch);
        out.addAll(large);
        if (manifest != null) out.addAll(fromManifest(manifest));
        try {
            URL b = new URL(base);
            out.add(new URL(b, "/apple-touch-icon.png").toString());
            out.addAll(small);
            out.add(new URL(b, "/favicon.ico").toString());
        } catch (IOException e) {
            out.addAll(small);
        }
        return out.size() > 10 ? out.subList(0, 10) : out;
    }

    private static List<String> fromManifest(String url) {
        List<String> out = new ArrayList<>();
        try {
            org.json.JSONArray icons = new org.json.JSONObject(new String(Net.get(url, 200_000).body, "UTF-8")).getJSONArray("icons");
            for (int i = 0; i < icons.length(); i++) {
                org.json.JSONObject o = icons.getJSONObject(i);
                String src = o.optString("src");
                if (o.optString("sizes").matches("(1[2-9]\\d|[2-5]\\d\\d)x.*") && !src.endsWith(".svg")) {
                    out.add(new URL(new URL(url), src).toString());
                }
            }
        } catch (Exception e) {
            // no usable manifest
        }
        return out;
    }

    private static Bitmap download(String url) {
        try {
            byte[] data = Net.get(url, 1_500_000).body;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return null;
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / (MAX * 2));
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            // Very wide pictures are logos, not icons.
            return b != null && b.getWidth() <= b.getHeight() * 1.6f ? b : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------ color

    /** The main color of an icon, used to tint its tile. */
    static int mainColor(Bitmap b, int fallback) {
        long r = 0, g = 0, bl = 0, weight = 0;
        float[] hsv = new float[3];
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                int p = b.getPixel(b.getWidth() * i / 16, b.getHeight() * j / 16);
                if (Color.alpha(p) < 128) continue;
                Color.colorToHSV(p, hsv);
                int w = (int) (hsv[1] * hsv[2] * 100);        // prefer strong colors over grey
                r += (long) Color.red(p) * w;
                g += (long) Color.green(p) * w;
                bl += (long) Color.blue(p) * w;
                weight += w;
            }
        }
        if (weight < 300) return fallback;
        return Color.rgb((int) (r / weight), (int) (g / weight), (int) (bl / weight));
    }

    /** How a picture sits on a tile's card (the Apple TV's SiteIcons.look). */
    static final class Look {
        final int edge;             // the colour of its own background when its edges are one solid colour, else 0
        final boolean dark;         // what's drawn is mostly dark (a dark logo on a see-through background)

        Look(int edge, boolean dark) {
            this.edge = edge;
            this.dark = dark;
        }
    }

    private static final java.util.Map<Bitmap, Look> LOOKS = new java.util.WeakHashMap<>();   // worked out once a picture

    static Look look(Bitmap image) {
        synchronized (LOOKS) {
            Look known = LOOKS.get(image);
            if (known != null) return known;
        }
        Look l = work(image);
        synchronized (LOOKS) {
            LOOKS.put(image, l);
        }
        return l;
    }

    private static Look work(Bitmap image) {
        int size = 24;
        Bitmap b = Bitmap.createScaledBitmap(image, size, size, true);
        // The outer two rings. Their colour is the median, not the average: a few anti-aliased or marked pixels
        // would tint an average, and the card's colour would then show next to the picture's own.
        List<Integer> solid = new ArrayList<>();
        int ring = 0;
        for (int d = 0; d <= 1; d++) {
            for (int i = d; i < size - d; i++) {
                int[] four = {b.getPixel(i, d), b.getPixel(i, size - 1 - d), b.getPixel(d, i), b.getPixel(size - 1 - d, i)};
                for (int p : four) {
                    ring++;
                    if (Color.alpha(p) > 229) solid.add(p);
                }
            }
        }
        int edge = 0;
        if (solid.size() > ring * 9 / 10) {
            int mr = median(solid, 16), mg = median(solid, 8), mb = median(solid, 0);
            List<Integer> spread = new ArrayList<>();
            for (int p : solid) spread.add(Math.abs(Color.red(p) - mr) + Math.abs(Color.green(p) - mg) + Math.abs(Color.blue(p) - mb));
            java.util.Collections.sort(spread);
            if (spread.get(spread.size() * 8 / 10) < 0.12f * 255) edge = Color.rgb(mr, mg, mb);
        }
        double lum = 0;
        int count = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int p = b.getPixel(x, y);
                if (Color.alpha(p) < 128) continue;
                lum += (0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p)) / 255;
                count++;
            }
        }
        if (b != image) b.recycle();
        return new Look(edge, count > 0 && lum / count < 0.33);
    }

    private static int median(List<Integer> pixels, int shift) {
        List<Integer> v = new ArrayList<>();
        for (int p : pixels) v.add((p >> shift) & 0xFF);
        java.util.Collections.sort(v);
        return v.get(v.size() / 2);
    }

    /** A colour's dark, night-sky version (the Apple TV's skyMix): amount 0 is the sky's indigo, 1 the colour. */
    static int skyMix(int color, float amount) {
        int r = 0x15, g = 0x16, b = 0x3A;
        return Color.rgb((int) (r + (Color.red(color) - r) * amount), (int) (g + (Color.green(color) - g) * amount),
                (int) (b + (Color.blue(color) - b) * amount));
    }
}

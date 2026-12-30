package com.familybrowser.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Shots {
    static final String OUT = "@OUT@";

    private Context prepare() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.loadFonts(c.getAssets());
        File icons = new File(c.getFilesDir(), "icons");
        icons.mkdirs();
        File[] from = new File("@ICONS@").listFiles();
        if (from != null) for (File f : from) Files.copy(f.toPath(), new File(icons, f.getName()).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return c;
    }

    private HomeScreen home(Context c, boolean watched) {
        return home(c, watched, null);
    }

    private HomeScreen home(Context c, boolean watched, Frames frames) {
        Icons icons = new Icons(c, host -> {});
        HomeScreen home = new HomeScreen(c, icons, () -> {});
        home.setFrames(frames);
        List<Site> sites = new ArrayList<>();
        sites.add(new Site("CrackStreams", "https://crackstreams.sc/", "crackstreams", null));
        sites.add(new Site("PPV", "https://ppv.st/", "ppv", null));
        sites.add(new Site("BuffStreams", "https://mybuffstreams.plus/", "buffstreams", null));
        sites.add(new Site("FlixTor", "https://flixtor.to/", "flixtor", null));
        sites.add(new Site("kisskh", "https://kisskh.co/", "kisskh", null));
        sites.add(new Site("Miruro", "https://www.miruro.tv/", "miruro", null));
        sites.add(new Site("BBC News", "https://www.bbc.com/news"));
        home.setSections(new HomeScreen.Sections() {
            @Override
            public String of(Site s) {
                int at = sites.indexOf(s);
                return at < 3 ? "Sports & Live TV" : at < 6 ? "Movies & TV shows" : "";
            }

            @Override
            public List<String> order() {
                return java.util.Arrays.asList("Sports & Live TV", "Movies & TV shows");
            }
        });
        if (watched) {
            List<Watched.Entry> w = new ArrayList<>();
            Watched.Entry e = new Watched.Entry("https://kisskh.co/Drama/The-First-Frost/Episode-2?id=1&ep=2", "The First Frost Episode 2");
            e.time = 1200; e.length = 2880;
            w.add(e);
            Watched.Entry f = new Watched.Entry("https://flixtor.to/watch/tv/1/severance/season/2/episode/3", "Severance Season 2 Episode 3");
            f.time = 600; f.length = 3300;
            w.add(f);
            home.setWatched(w);
        }
        home.show(sites, 0);
        return home;
    }

    /** The drawing tool leaves out one-line shortened text: draw it plain (the TV shortens it with "..."). */
    private static void plain(View v) {
        if (v instanceof android.widget.TextView && ((android.widget.TextView) v).getEllipsize() != null) {
            android.widget.TextView t = (android.widget.TextView) v;
            t.setEllipsize(null);
            t.setHorizontallyScrolling(false);
            t.setMaxLines(1);
        }
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) plain(((android.view.ViewGroup) v).getChildAt(i));
    }

    private static void save(View v, String name) throws Exception {
        int w = 1920, h = 1080;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        ShadowLooper.idleMainLooper();
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        plain(v);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        new File(OUT).mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(OUT, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
    }

    /** Marks the n-th focusable view as chosen (the drawing has no real focus). */
    private static int pick(View v, int n) {
        if (v.isFocusable() && v.getBackground() != null && !(v instanceof android.widget.FrameLayout)) { if (n == 0) v.setSelected(true); return n - 1; }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount() && n >= 0; i++) n = pick(g.getChildAt(i), n);
        }
        return n;
    }

    @Test public void homeScreen() throws Exception {
        Context c = prepare();
        save(home(c, true).view, "home");
        save(home(c, false).view, "home-plain");
    }

    /** The sky with a shooting star halfway across (it flies every 45 s to 2 min on the TV). */
    @Test public void shootingStar() throws Exception {
        Context c = prepare();
        NightSky sky = new NightSky(Ui.px(c, 1.5f), true);
        java.lang.reflect.Field next = NightSky.class.getDeclaredField("nextStar");
        next.setAccessible(true);
        next.setLong(sky, 1);                          // due at once
        View v = new View(c);
        v.setBackground(sky);
        save(v, "sky-star-start");
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(550));
        save(v, "sky-star");
    }

    @Test public void settingsSheet() throws Exception {
        Context c = prepare();
        FrameLayout screen = new FrameLayout(c);
        screen.addView(home(c, false).view);
        Sheet s = new Sheet(c, Ui.icon(c, R.drawable.ic_settings, c.getColor(R.color.focus)), "Settings", "KTV 2.21")
                .section("Remote")
                .setting(R.drawable.ic_link, "Arrows", () -> "Jump between links", () -> {})
                .setting(R.drawable.ic_tune, "Pointer speed", () -> "Normal", () -> {})
                .setting(R.drawable.ic_zoom_in, "Big pointer", () -> "Off", () -> {})
                .section("Videos")
                .setting(R.drawable.ic_fullscreen, "Play in full screen", () -> "On", () -> {})
                .setting(R.drawable.ic_pause, "Ask if still watching", () -> "After 3 hours", () -> {})
                .section("Websites")
                .setting(R.drawable.ic_shield, "Block ads and pop-ups", () -> "On", () -> {})
                .more(R.drawable.ic_key, "Saved sign-ins", () -> {});
        screen.addView(s.root);
        save(screen, "settings-unfocused");
        pick(s.root, 1);
        save(screen, "settings-chosen");
    }

    @Test public void bar() throws Exception {
        Context c = prepare();
        FrameLayout screen = new FrameLayout(c);
        View page = new View(c);
        page.setBackgroundColor(0xFF2A2A2A);
        screen.addView(page);
        Bar b = new Bar(c, HomeScreen.picture(c, null, "kisskh", 0xFF8A6FA8, 28), "The First Frost Episode 2", "kisskh.co", () -> {})
                .button(R.drawable.ic_home, "My Websites", true, false, () -> {})
                .button(R.drawable.ic_arrow_back, "Back", true, false, () -> {})
                .button(R.drawable.ic_refresh, "Reload", true, false, () -> {})
                .button(R.drawable.ic_fullscreen, "Full screen", true, false, () -> {});
        b.label("My Websites");
        screen.addView(b.root);
        pick(b.root, 1);
        save(screen, "bar");
    }

    // ------------------------------------------------------------ pictures of shows, the video's controls

    /** Stand-ins for moments of shows (the TV copies real ones from the screen): 0 a sunset by the sea, 1 a city at night. */
    private static Bitmap scene(int w, int h, int kind) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        java.util.Random r = new java.util.Random(kind + 7);
        if (kind == 0) {
            p.setShader(new android.graphics.LinearGradient(0, 0, 0, h * 0.62f, 0xFF3B2A6B, 0xFFF29A5C, android.graphics.Shader.TileMode.CLAMP));
            k.drawRect(0, 0, w, h * 0.62f, p);
            p.setShader(null);
            p.setColor(0xFFFFE2A6);
            k.drawCircle(w * 0.62f, h * 0.55f, h * 0.11f, p);
            p.setShader(new android.graphics.LinearGradient(0, h * 0.62f, 0, h, 0xFF8E5A6B, 0xFF1E2448, android.graphics.Shader.TileMode.CLAMP));
            k.drawRect(0, h * 0.62f, w, h, p);
            p.setShader(null);
            p.setColor(0x66FFE2A6);
            for (int i = 0; i < 14; i++) k.drawRect(w * 0.56f + r.nextInt((int) (w * 0.12f)), h * (0.65f + i * 0.022f), w * 0.6f + r.nextInt((int) (w * 0.12f)), h * (0.655f + i * 0.022f), p);
            p.setColor(0xFF20162E);
            android.graphics.Path hill = new android.graphics.Path();
            hill.moveTo(0, h * 0.62f); hill.lineTo(w * 0.12f, h * 0.44f); hill.lineTo(w * 0.24f, h * 0.53f); hill.lineTo(w * 0.36f, h * 0.62f); hill.close();
            k.drawPath(hill, p);
            p.setColor(0xFF120D1C);
            k.drawRect(w * 0.18f, h * 0.70f, w * 0.20f, h * 0.86f, p);
            k.drawCircle(w * 0.19f, h * 0.68f, h * 0.025f, p);
        } else {
            p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, 0xFF0B1230, 0xFF2B3A6E, android.graphics.Shader.TileMode.CLAMP));
            k.drawRect(0, 0, w, h, p);
            p.setShader(null);
            for (int x = 0; x < w; ) {
                int bw = w / 14 + r.nextInt(w / 12), top = (int) (h * (0.25f + r.nextFloat() * 0.4f));
                p.setColor(0xFF0A0F22 + r.nextInt(3) * 0x020304);
                k.drawRect(x, top, x + bw, h, p);
                for (int y = top + h / 40; y < h - h / 30; y += h / 22) {
                    for (int wx = x + w / 200 + 2; wx < x + bw - w / 100; wx += w / 70) {
                        if (r.nextFloat() < 0.45f) {
                            p.setColor(r.nextFloat() < 0.8f ? 0xFFFFD27A : 0xFF9FD3FF);
                            k.drawRect(wx, y, wx + w / 140f, y + h / 60f, p);
                        }
                    }
                }
                x += bw + 2;
            }
            p.setColor(0xFFF4EFE9);
            k.drawCircle(w * 0.8f, h * 0.16f, h * 0.05f, p);
        }
        return b;
    }

    private static Frames framesFor(Context c, String[] urls, Bitmap[] pictures) throws Exception {
        Frames f = new Frames(c);
        int[] kept = {0};
        for (int i = 0; i < urls.length; i++) f.offer(urls[i], pictures[i], k -> kept[0]++);
        for (int i = 0; i < 300 && kept[0] < urls.length; i++) { Thread.sleep(10); ShadowLooper.idleMainLooper(); }
        return f;
    }

    @Test public void continueWatchingPictures() throws Exception {
        Context c = prepare();
        Frames f = framesFor(c, new String[]{"https://kisskh.co/Drama/The-First-Frost/Episode-2?id=1&ep=2",
                "https://flixtor.to/watch/tv/1/severance/season/2/episode/3"},
                new Bitmap[]{scene(Frames.W, Frames.H, 0), scene(Frames.W, Frames.H, 1)});
        HomeScreen home = home(c, true, f);
        save(home.view, "home-pictures");
        home.move(0, -1);                              // up onto Continue watching: its first tile chosen
        save(home.view, "home-pictures-chosen");
    }

    @Test public void carryingOn() throws Exception {
        Context c = prepare();
        Loading l = new Loading(c);
        l.showCover(Loading.still(c, scene(Frames.W, Frames.H, 0)), 384, 216, "The First Frost Episode 2", null);
        save(l, "carry-on");
    }

    @Test public void videoControls() throws Exception {
        Context c = prepare();
        FrameLayout screen = new FrameLayout(c);
        android.widget.ImageView picture = new android.widget.ImageView(c);
        picture.setImageBitmap(scene(1920, 1080, 0));
        picture.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        screen.addView(picture);
        Hud hud = new Hud(c);
        hud.setTitle("The First Frost Episode 2", "kisskh.co");
        hud.setHints("OK", "Play or pause", "\u25c0 \u25b6", "Skip 10 seconds", "\u25b2", "Menu", "Back", "Exit full screen");
        screen.addView(hud);
        org.json.JSONObject s = new org.json.JSONObject().put("time", 1234).put("length", 2880).put("playing", false);
        hud.paused(s);
        hud.animate().cancel();
        hud.setAlpha(1);
        save(screen, "video-paused");
        hud.show(R.drawable.ic_forward_10, "+30 seconds", s.put("playing", true), 2200);
        hud.animate().cancel();
        hud.setAlpha(1);
        save(screen, "video-skip");
    }
}

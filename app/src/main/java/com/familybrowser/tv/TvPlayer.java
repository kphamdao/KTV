package com.familybrowser.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Plays a page's video with the TV's own player, completely without the page:
 * no ads, no hidden layers, nothing to click by mistake.
 */
final class TvPlayer extends Overlay implements SurfaceHolder.Callback {
    interface Listener {
        /** Playing ended; problem is null unless it failed. */
        void onPlayerClosed(String problem);
    }

    private final Context c;
    private final Streams.Stream stream;
    private final Listener listener;
    private final SurfaceView surface;
    private final Hud hud;
    private final ProgressBar busy;
    private final HoldKey ok = new HoldKey(this::toggle, this::toggle);
    private MediaPlayer player;
    private boolean ready;
    private int startAt;
    private final Skips skips = new Skips(this::skip, this::gathered);
    private String problem;
    private SurfaceHolder holder;
    private boolean played, closed;
    private int retries;
    // The sound, shared with the TV: Google Assistant listening lowers it, another app playing pauses it (as the page's
    // own player does; Android's MediaPlayer doesn't by itself).
    private AudioFocusRequest focus;
    private boolean pausedForOther;
    private static final int MAX_RETRIES = 3;
    private static final long STALL_MS = 25000;
    private final Runnable again = this::start;
    private final Runnable stalled = () -> {
        if (player == null) return;
        if (retries < MAX_RETRIES) reconnect();
        else fail();
    };
    /** A stream that never gets going (no error, no picture) would spin for ever (the Apple TV's 1.5). */
    private static final long START_MS = 30000;
    private final Runnable neverStarted = () -> {
        if (player == null || ready) return;
        if (played && retries < MAX_RETRIES) reconnect();     // it played before: the network, most likely
        else fail();
    };

    TvPlayer(Context context, Streams.Stream stream, int startAtSeconds, Listener listener) {
        super(context, 0xFF000000);
        c = context;
        this.stream = stream;
        this.listener = listener;
        startAt = startAtSeconds;
        surface = new SurfaceView(c);
        surface.setKeepScreenOn(true);                   // while it starts and plays; paused, the screen saver may come
        surface.getHolder().addCallback(this);
        Ui.makeFocusable(surface);
        root.addView(surface, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        busy = new ProgressBar(c);
        root.addView(busy, new FrameLayout.LayoutParams(Ui.px(c, 64), Ui.px(c, 64), Gravity.CENTER));
        hud = new Hud(c);
        hud.setHints("OK", "Play or pause", "\u25c0 \u25b6", "Skip 10 seconds", "Back", "Return to the page");
        root.addView(hud);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        this.holder = holder;
        start();
    }

    private void start() {
        if (closed || holder == null || player != null) return;
        if ("127.0.0.1".equals(stream.uri.getHost())) StreamUnwrap.get().keepUp();   // a stream unwrapped by this app: its server too
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            Map<String, String> headers = new HashMap<>(stream.headers);
            String cookies = CookieManager.getInstance().getCookie(stream.uri.toString());
            if (cookies != null) headers.put("Cookie", cookies);
            player.setDataSource(c, stream.uri, headers);
            player.setDisplay(holder);
            player.setOnPreparedListener(p -> {
                surface.removeCallbacks(neverStarted);
                ready = true;
                played = true;
                retries = 0;                        // it works again: allow new retries later
                busy.setVisibility(View.GONE);
                if (startAt > 0 && p.getDuration() > (startAt + 10) * 1000) p.seekTo(startAt * 1000);
                p.start();
                takeSound();
                surface.setKeepScreenOn(true);
                hud.show(0, "", state(), 5000);
            });
            player.setOnVideoSizeChangedListener((p, w, h) -> fit(w, h));
            player.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    busy.setVisibility(View.VISIBLE);
                    // A live stream can wait forever after the network drops: start again then.
                    surface.removeCallbacks(stalled);
                    surface.postDelayed(stalled, STALL_MS);
                }
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    busy.setVisibility(View.GONE);
                    surface.removeCallbacks(stalled);
                }
                return false;
            });
            player.setOnErrorListener((p, what, extra) -> {
                // Once it has played, an error is usually the network: try again a few times.
                if (played && retries < MAX_RETRIES) reconnect();
                else fail();
                return true;
            });
            player.setOnCompletionListener(p -> {
                if (ready) close();
            });
            surface.removeCallbacks(neverStarted);
            surface.postDelayed(neverStarted, START_MS);
            player.prepareAsync();
        } catch (Exception e) {
            fail();
        }
    }

    private void takeSound() {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        AudioManager audio = c.getSystemService(AudioManager.class);
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                    .setOnAudioFocusChangeListener(this::soundChanged, surface.getHandler() != null ? surface.getHandler()
                            : new android.os.Handler(android.os.Looper.getMainLooper()))
                    .build();                               // a short sound (the Assistant): Android lowers this one
        }
        audio.requestAudioFocus(focus);
    }

    private void soundChanged(int change) {
        if (closed || player == null || !ready) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (!player.isPlaying()) return;
            toggle();                                       // paused, with the symbol showing
            pausedForOther = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;   // back by itself after
        } else if (change == AudioManager.AUDIOFOCUS_GAIN && pausedForOther && !player.isPlaying()) {
            toggle();
        }
    }

    /** Lets go of the player and starts it again a little later (2, 4, then 8 seconds). */
    private void reconnect() {
        surface.removeCallbacks(stalled);
        surface.removeCallbacks(neverStarted);
        if (player != null) {
            if (ready && player.getDuration() > 0) startAt = player.getCurrentPosition() / 1000;
            player.release();
            player = null;
        }
        ready = false;
        retries++;
        busy.setVisibility(View.VISIBLE);
        hud.show(0, "Reconnecting\u2026", state(), 3000);
        surface.removeCallbacks(again);
        surface.postDelayed(again, 2000L << (retries - 1));
    }

    private void fail() {
        problem = "The TV player can't play this one. Please watch it on the page.";
        surface.post(this::close);
    }

    /** Biggest size that fits the screen without stretching the picture. */
    private void fit(int w, int h) {
        if (w <= 0 || h <= 0 || root.getWidth() == 0) return;
        float scale = Math.min(root.getWidth() / (float) w, root.getHeight() / (float) h);
        ViewGroup.LayoutParams lp = surface.getLayoutParams();
        lp.width = Math.round(w * scale);
        lp.height = Math.round(h * scale);
        surface.setLayoutParams(lp);
    }

    private JSONObject state() {
        JSONObject s = new JSONObject();
        try {
            int length = ready ? player.getDuration() : 0;
            s.put("length", length > 0 ? length / 1000.0 : 0);
            s.put("live", ready && length <= 0);
            s.put("time", ready ? player.getCurrentPosition() / 1000.0 : 0);
            s.put("playing", ready && player.isPlaying());
        } catch (JSONException e) {
            // plain numbers can't fail
        }
        return s;
    }

    private void toggle() {
        if (!ready) return;
        if (player.isPlaying()) player.pause();
        else player.start();
        boolean playing = player.isPlaying();
        if (playing) takeSound();
        pausedForOther = false;
        surface.setKeepScreenOn(playing);
        if (playing) hud.show(R.drawable.ic_play_arrow, "", state(), 1500);
        else hud.paused(state());
    }

    /** What is playing and on which website, for the top of the screen. */
    void setTitle(String title, String site) {
        hud.setTitle(title, site);
    }

    /** Nobody has pressed a button for hours: pause, and ask (OK carries on). */
    void askStillWatching() {
        if (!ready || !player.isPlaying()) return;
        toggle();
        hud.show(R.drawable.ic_pause, "Still watching? Press OK", state(), 0);
    }

    // For the TV's media controls (Google Assistant, the "now playing" panel).
    void play() {
        if (ready && !player.isPlaying()) toggle();
    }

    void pause() {
        if (ready && player.isPlaying()) toggle();
    }

    void skip(int seconds) {
        if (!ready || player.getDuration() <= 0) return;
        player.seekTo(Math.max(0, Math.min(player.getDuration() - 500, player.getCurrentPosition() + seconds * 1000)));
        hud.show(seconds < 0 ? R.drawable.ic_replay_10 : R.drawable.ic_forward_10,
                Skips.label(seconds), state(), 2200);
    }

    /** Like the page's video state: found, playing, time, length, live. */
    JSONObject mediaState() {
        JSONObject s = state();
        try {
            s.put("found", ready);
            s.put("playing", ready && player.isPlaying());
        } catch (JSONException e) {
            // plain values can't fail
        }
        return s;
    }

    private void seek(int direction, int repeat) {
        if (!ready || player.getDuration() <= 0) return;
        skips.press(direction, repeat);
    }

    /** The progress bar while skips are gathered: where it will land. */
    private void gathered(int seconds, String label) {
        if (!ready) return;
        JSONObject s = state();
        try {
            double length = s.optDouble("length", 0);
            s.put("time", Math.max(0, Math.min(length, s.optDouble("time", 0) + seconds)));
        } catch (JSONException e) {
            // plain numbers can't fail
        }
        hud.show(seconds < 0 ? R.drawable.ic_replay_10 : R.drawable.ic_forward_10, label, s, 2200);
    }

    @Override
    boolean onKey(KeyEvent event) {
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                ok.handle(event);
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (down && event.getRepeatCount() == 0) toggle();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down) seek(-1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down) seek(1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) hud.show(0, "", state(), 4000);
                return true;
            default:
                return false;
        }
    }

    @Override
    View firstFocus() {
        return surface;
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        // The app went to the background (or we are closing): remember the place and let go.
        this.holder = null;
        surface.removeCallbacks(again);
        surface.removeCallbacks(stalled);
        surface.removeCallbacks(neverStarted);
        if (player == null) return;
        if (ready) startAt = player.getCurrentPosition() / 1000;
        ready = false;
        player.release();
        player = null;
    }

    @Override
    void onClosed() {
        closed = true;
        skips.cancel();
        surface.removeCallbacks(again);
        surface.removeCallbacks(stalled);
        surface.removeCallbacks(neverStarted);
        ok.reset();
        hud.hide();
        if (player != null) player.release();
        player = null;
        if (focus != null && android.os.Build.VERSION.SDK_INT >= 26) c.getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        listener.onPlayerClosed(problem);
    }
}

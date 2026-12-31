package com.familybrowser.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;

/** The soft "tok" of moving from one thing to the next on My Websites (res/raw/tick.wav, made by art/make_tick.py). */
final class Sounds {
    private static final int APART_MS = 55;     // holding an arrow: not one on top of the other
    private final SoundPool pool;
    private final int tick;
    private boolean ready;
    private long last;

    /** Reads the sound in the background: the first moves may still be silent. */
    Sounds(Context c) {
        pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        pool.setOnLoadCompleteListener((p, id, status) -> ready = status == 0);
        tick = pool.load(c, R.raw.tick, 1);
    }

    /** One step: a touch higher going up, lower going down. */
    void move(int dy) {
        long now = SystemClock.uptimeMillis();
        if (!ready || now - last < APART_MS) return;
        last = now;
        pool.play(tick, 0.7f, 0.7f, 1, 0, dy < 0 ? 1.08f : dy > 0 ? 0.94f : 1f);
    }

    void release() {
        ready = false;
        pool.release();
    }
}

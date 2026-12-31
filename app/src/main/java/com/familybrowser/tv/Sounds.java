package com.familybrowser.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;

/** The soft, muffled "thut" of moving from one thing to the next on My Websites (res/raw/tick.wav, made by art/make_tick.py). */
final class Sounds {
    private static final float VOLUME = 0.116f;  // quiet: it stays in the background, well under any video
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

    /** One step (the same sound every way: two pitches made a tune of it). */
    void move() {
        long now = SystemClock.uptimeMillis();
        if (!ready || now - last < APART_MS) return;
        last = now;
        pool.play(tick, VOLUME, VOLUME, 1, 0, 1f);
    }

    void release() {
        ready = false;
        pool.release();
    }
}

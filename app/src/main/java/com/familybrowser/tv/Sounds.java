package com.familybrowser.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;

/** The soft, muffled "thut" of moving from one thing to the next on My Websites (res/raw/tick.wav, made by art/make_tick.py). */
final class Sounds {
    /** How loud it can be (Settings), each step about 5 dB: how loud TVs are set differs a lot. */
    static final String[] LEVELS = {"Off", "Soft", "Medium", "Loud"};
    static final int MEDIUM = 2;
    private static final float[] VOLUMES = {0, 0.109f, 0.194f, 0.345f};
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
    void move(int level) {
        long now = SystemClock.uptimeMillis();
        if (!ready || level <= 0 || now - last < APART_MS) return;
        last = now;
        float volume = VOLUMES[Math.min(level, VOLUMES.length - 1)];
        pool.play(tick, volume, volume, 1, 0, 1f);
    }

    void release() {
        ready = false;
        pool.release();
    }
}

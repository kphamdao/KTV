package com.familybrowser.tv;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.SystemClock;

/**
 * The TV's own media controls for the video on screen: Google Assistant ("Hey Google, pause",
 * "skip forward 30 seconds"), the system's "now playing" panel, and media buttons the app itself
 * doesn't take. Active only while there is a video; otherwise other apps get those commands.
 */
final class MediaControls {
    interface Player {
        void play();
        void pause();
        /** Skips forward (positive) or back (negative) this many seconds. */
        void skip(int seconds);
    }

    private final MediaSession session;
    private String shownTitle, shownSite;
    private long shownLength = -2;
    // The last known place in the video, to turn "go to 12:30" into a skip.
    private long positionMs, positionAt;
    private boolean playing;

    @SuppressWarnings("deprecation")                  // the flags are needed before Android 8
    MediaControls(Context context, Player player) {
        session = new MediaSession(context, "KBrowser");
        if (Build.VERSION.SDK_INT < 26) {
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        }
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                player.play();
            }

            @Override
            public void onPause() {
                player.pause();
            }

            @Override
            public void onStop() {
                player.pause();
            }

            @Override
            public void onFastForward() {
                player.skip(30);
            }

            @Override
            public void onRewind() {
                player.skip(-10);
            }

            @Override
            public void onSkipToNext() {
                player.skip(30);
            }

            @Override
            public void onSkipToPrevious() {
                player.skip(-30);
            }

            @Override
            public void onSeekTo(long to) {
                int seconds = (int) ((to - position()) / 1000);
                if (seconds != 0) player.skip(seconds);
            }
        });
    }

    private long position() {
        return positionMs + (playing ? SystemClock.elapsedRealtime() - positionAt : 0);
    }

    /** What is on screen now. found false: no video, so the controls go quiet. */
    void update(boolean found, boolean isPlaying, double seconds, double lengthSeconds, boolean live,
                String title, String site) {
        if (!found) {
            clear();
            return;
        }
        playing = isPlaying;
        positionMs = Math.max(0, Math.round(seconds * 1000));
        positionAt = SystemClock.elapsedRealtime();
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_STOP;
        if (!live) {
            actions |= PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        }
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        live ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : positionMs, isPlaying ? 1f : 0f, positionAt)
                .build());
        long length = live || lengthSeconds <= 0 ? -1 : Math.round(lengthSeconds * 1000);
        if (!equal(title, shownTitle) || !equal(site, shownSite) || length != shownLength) {
            MediaMetadata.Builder m = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title == null ? "" : title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, site == null ? "" : site);
            if (length > 0) m.putLong(MediaMetadata.METADATA_KEY_DURATION, length);
            session.setMetadata(m.build());
            shownTitle = title;
            shownSite = site;
            shownLength = length;
        }
        if (!session.isActive()) session.setActive(true);
    }

    /** No video (any more): let other apps have the commands. */
    void clear() {
        playing = false;
        if (!session.isActive()) return;
        session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_NONE, 0, 0f).build());
        session.setActive(false);
    }

    void release() {
        session.setActive(false);
        session.release();
    }

    private static boolean equal(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}

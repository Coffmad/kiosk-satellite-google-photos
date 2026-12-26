// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import java.io.IOException;

/**
 * Streams one video over its still frame. It stays invisible until the first video frame is drawn, so the still
 * frame covers the loading time and stays up if the video cannot play. Main thread only. A TextureView, because
 * Kiosk Satellite composes plugin views into a texture, where a SurfaceView would not show.
 */
final class VideoView extends TextureView implements TextureView.SurfaceTextureListener {
    /** Nearly invisible rather than 0, so Android keeps drawing the view and creates its surface. */
    private static final float HIDDEN = 0.01f;
    private static final long REVEAL_MS = 250;
    /** Long side of the last frame kept for the crossfade to the next photo. */
    private static final int LAST_FRAME = 1280;

    final Native.Video video;
    private final long startAt;
    private MediaPlayer player;
    private Surface surface;
    private int address;
    private boolean prepared;
    private boolean windowVisible;
    private boolean revealed;
    private boolean over;

    /** StartAt is the earliest time to play, in epoch milliseconds, so that the video waits for the crossfade. */
    VideoView(Context context, Native.Video video, long startAt) {
        super(context);
        this.video = video;
        this.startAt = startAt;
        setOpaque(false);
        setAlpha(HIDDEN);
        setSurfaceTextureListener(this);
    }

    void setWindowVisible(boolean visible) {
        windowVisible = visible;
        play();
    }

    /** The frame on screen, or null when the video has not started. */
    Bitmap lastFrame() {
        if (!revealed || !isAvailable() || getWidth() <= 0 || getHeight() <= 0) return null;
        float scale = Math.min(1, (float) LAST_FRAME / Math.max(getWidth(), getHeight()));
        try {
            return getBitmap(Math.max(1, Math.round(getWidth() * scale)), Math.max(1, Math.round(getHeight() * scale)));
        } catch (OutOfMemoryError tooLarge) {
            return null;
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        if (over) return;
        surface = new Surface(texture);
        open();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        MediaPlayer old = take();
        Surface target = surface;
        surface = null;
        if (old == null) {
            if (target != null) target.release();
            return true;
        }
        // The player draws into the surface until it is released, so the surface goes after it.
        release(old, () -> {
            if (target != null) target.release();
            texture.release();
        });
        return false;
    }

    /** Opens the current address, or the next one that can be opened. */
    private void open() {
        while (address < video.urls.length) {
            MediaPlayer next = new MediaPlayer();
            try {
                next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
                next.setSurface(surface);
                float volume = video.sound ? 1 : 0;
                next.setVolume(volume, volume);
                next.setOnPreparedListener(ready -> {
                    if (ready != player) return;
                    prepared = true;
                    play();
                });
                next.setOnInfoListener((source, what, extra) -> {
                    if (source == player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) reveal();
                    return false;
                });
                next.setOnCompletionListener(source -> {
                    if (source != player) return;
                    over = true;
                    video.listener.ended(video);
                });
                next.setOnErrorListener((source, what, extra) -> {
                    if (source == player) retry();
                    return true;
                });
                next.setDataSource(video.urls[address]);
                player = next;
                next.prepareAsync();
                return;
            } catch (IOException | RuntimeException unusable) {
                player = null;
                release(next, null);
                address++;
            }
        }
        fail();
    }

    /** After an error: the next address, unless the video already showed, when starting over would look broken. */
    private void retry() {
        MediaPlayer old = take();
        if (old != null) release(old, null);
        address++;
        if (revealed || surface == null) fail();
        else open();
    }

    private void fail() {
        if (over) return;
        over = true;
        video.listener.failed(video);
    }

    private void play() {
        if (player == null || !prepared || over) return;
        try {
            if (!windowVisible) {
                if (player.isPlaying()) player.pause();
                return;
            }
            long wait = startAt - System.currentTimeMillis();
            if (wait > 0) postDelayed(this::play, wait);
            else if (!player.isPlaying()) player.start();
        } catch (IllegalStateException broken) {
            retry();
        }
    }

    private void reveal() {
        if (revealed) return;
        revealed = true;
        animate().alpha(1).setDuration(REVEAL_MS);
        video.listener.started(video);
    }

    private MediaPlayer take() {
        MediaPlayer old = player;
        player = null;
        prepared = false;
        return old;
    }

    /** Releasing a player that waits on the network can block, so it never happens on the main thread. */
    private static void release(MediaPlayer old, Runnable then) {
        Thread thread = new Thread(() -> {
            try {
                old.release();
            } finally {
                if (then != null) then.run();
            }
        }, "shared-album-video-release");
        thread.setDaemon(true);
        thread.start();
    }
}

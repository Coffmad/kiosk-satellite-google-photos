// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import java.io.IOException;

/**
 * Plays one video over its still frame. It stays invisible until the first video frame is drawn, so the still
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
    private final Handler main = new Handler(Looper.getMainLooper());
    private VideoBuffer buffer;
    private MediaPlayer player;
    private Surface surface;
    private int address;
    private boolean prepared;
    private boolean windowVisible;
    private boolean revealed;
    private boolean over;
    private boolean sound;
    /** Slider position, 0 to 1, within the tablet's own volume. */
    private float volume;
    private boolean audible;

    /** StartAt is the earliest time to play, in epoch milliseconds, so that the video waits for the crossfade. */
    VideoView(Context context, Native.Video video, long startAt, float volume) {
        super(context);
        this.volume = volume;
        this.sound = video.sound;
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

    /** Turns the sound on or off, also while the video plays. */
    void setSound(boolean on) {
        sound = on;
        if (player != null) applySound(player);
    }

    boolean sound() { return sound; }

    void setVolume(float level) {
        volume = level;
        if (player != null) applySound(player);
    }

    /** Whether the video is on screen and has sound to turn on. */
    boolean audible() { return revealed && audible; }

    private void applySound(MediaPlayer target) {
        float gain = sound ? Native.gain(volume) : 0;
        try {
            target.setVolume(gain, gain);
        } catch (IllegalStateException broken) {
            // Its error listener deals with a player that failed.
        }
    }

    private static boolean hasAudio(MediaPlayer ready) {
        try {
            for (MediaPlayer.TrackInfo track : ready.getTrackInfo()) {
                if (track.getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) return true;
            }
            return false;
        } catch (RuntimeException unknown) {
            return true;
        }
    }

    private void redrawParent() {
        if (getParent() instanceof View) ((View) getParent()).invalidate();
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

    /** Loads the start of the current address, then hands it to a player. */
    private void open() {
        if (address >= video.urls.length) {
            fail();
            return;
        }
        VideoBuffer next = new VideoBuffer(video.urls[address]);
        buffer = next;
        next.open(error -> main.post(() -> {
            if (next != buffer) return;
            if (error != null) retry();
            else prepare(next);
        }));
    }

    private void prepare(VideoBuffer source) {
        MediaPlayer next = new MediaPlayer();
        player = next;
        try {
            next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            next.setSurface(surface);
            applySound(next);
            next.setOnPreparedListener(ready -> {
                if (ready != player) return;
                prepared = true;
                audible = hasAudio(ready);
                play();
            });
            next.setOnInfoListener((from, what, extra) -> {
                if (from == player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) reveal();
                return false;
            });
            next.setOnCompletionListener(from -> {
                if (from != player || over) return;
                over = true;
                video.listener.ended(video);
            });
            next.setOnErrorListener((from, what, extra) -> {
                if (from == player) retry();
                return true;
            });
            next.setDataSource(new Source(source));
            next.prepareAsync();
        } catch (RuntimeException unusable) {
            retry();
        }
    }

    /** Lets the player read from the buffer. */
    private static final class Source extends MediaDataSource {
        private final VideoBuffer buffer;

        Source(VideoBuffer buffer) { this.buffer = buffer; }

        @Override public int readAt(long position, byte[] target, int offset, int count) throws IOException {
            return buffer.read(position, target, offset, count);
        }

        @Override public long getSize() { return buffer.size(); }

        @Override public void close() { buffer.close(); }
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
        audible = false;
        redrawParent();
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
        redrawParent();
        video.listener.started(video);
    }

    private MediaPlayer take() {
        MediaPlayer old = player;
        // Closed first, so that a player waiting for data can be released.
        if (buffer != null) buffer.close();
        buffer = null;
        player = null;
        prepared = false;
        return old;
    }

    /** Releasing a player can block, so it never happens on the main thread. */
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

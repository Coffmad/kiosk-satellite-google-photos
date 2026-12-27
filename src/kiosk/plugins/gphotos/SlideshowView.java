// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Draws native screensaver scenes: each photo filled or fitted, over its blurred copy or a plain color, slowly
 * zooming and fading in over the one before. Timing comes from the scene, so a view created halfway through a
 * photo, such as when the screensaver starts, shows it exactly as far along as it is. A video plays in a child view
 * placed exactly over its still frame, with a button and a slider for its sound when Kiosk Satellite hands touches over.
 */
final class SlideshowView extends ViewGroup implements Native.Display {
    /** Width of the sound button, in hundredths of the short side. */
    private static final float BUTTON = 9;
    /** Height of the volume slider above the button, the gap between them, and the slider's track inset. */
    private static final float SLIDER = 38;
    private static final float GAP = 2;
    private static final float INSET = 4.5f;
    /** Shortest sideways swipe that changes the photo, and the most a finger may drift in a tap. */
    private static final float SWIPE = 8;
    private static final float DRIFT = 3;

    /** What the finger went down on. */
    private enum Touch { NONE, OUTSIDE, BUTTON, SLIDER }

    private final Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint blurPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint();
    private final TextPaint captionPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint detailPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private KsTheme theme;
    private Native.Scene scene;
    private boolean visible;
    private boolean failed;
    /** The playing video, or null while a photo shows. */
    private VideoView video;
    /** The frame a video stopped at, which the next photo fades from in place of the still frame. */
    private Bitmap lastFrame;
    private Native.Video lastFrameOf;
    /** What touches do, or null when Kiosk Satellite keeps them and there is no sound button. */
    private final Native.Controls controls;
    private final Paint buttonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path speaker = new Path();
    private final Native.Screen screen;
    private Touch touch = Touch.NONE;
    /** The volume before a drag, restored when the drag ends in silence, which mutes instead. */
    private float volumeBefore;
    private float downX;
    private float downY;

    SlideshowView(Context context, KsTheme theme, Native.Screen screen, Native.Controls controls) {
        super(context);
        this.screen = screen;
        this.controls = controls;
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        wavePaint.setColor(Color.WHITE);
        setWillNotDraw(false);
        this.theme = theme;
        // The blurred copy is darkened to half brightness, like the HTML renderer's brightness(.5).
        ColorMatrix darker = new ColorMatrix();
        darker.setScale(0.5f, 0.5f, 0.5f, 1f);
        blurPaint.setColorFilter(new ColorMatrixColorFilter(darker));
        captionPaint.setColor(Color.WHITE);
        titlePaint.setColor(0xFFEEEEEE);
        detailPaint.setColor(0xFFBBBBBB);
        applyTheme();
    }

    void setTheme(KsTheme next) {
        theme = next;
        applyTheme();
        invalidate();
    }

    private void applyTheme() {
        captionPaint.setTypeface(theme.typeface(400));
        titlePaint.setTypeface(theme.typeface(400));
        detailPaint.setTypeface(theme.typeface(400));
    }

    /** From the worker thread. */
    @Override
    public void show(Native.Scene next) {
        post(() -> {
            scene = next;
            failed = false;
            guarded(this::syncVideo);
            invalidate();
        });
    }

    /** Plays the scene's video, if any, and stops the one before. The same video in a new scene plays on. */
    private void syncVideo() {
        Native.Layer layer = scene == null ? null : scene.current;
        Native.Video wanted = layer == null || !isAttachedToWindow() ? null : layer.video;
        if (video != null && video.video != wanted) {
            lastFrame = null;
            lastFrameOf = null;
            if (scene != null && scene.previous != null && scene.previous.video == video.video) {
                lastFrame = video.lastFrame();
                lastFrameOf = video.video;
            }
            VideoView old = video;
            video = null;
            // Leaving the window destroys its surface, which stops and releases the player.
            removeView(old);
        }
        if (wanted != null && video == null) {
            Slides.Style style = scene.style;
            long fade = scene.previous != null && style.crossfade ? Math.round(style.fadeSeconds * 1000) : 0;
            // Every video starts with the sound the setting asks for. The button changes only the one on screen.
            // The volume carries over, but without a slider to change it a video plays at the tablet's volume.
            video = new VideoView(getContext(), wanted, scene.fadeStart + fade, controls == null ? 1 : screen.volume());
            // A finger still down belonged to the video before.
            if (touch == Touch.SLIDER) endSlide();
            if (touch != Touch.OUTSIDE) touch = Touch.NONE;
            video.setWindowVisible(visible);
            addView(video);
        }
        placeVideo();
    }

    /** Puts the video exactly over its still frame. A filled video reaches past the edges, where it is clipped. */
    private void placeVideo() {
        int width = getWidth(), height = getHeight();
        if (video == null || scene == null || scene.current == null || width == 0 || height == 0) return;
        place(scene.current, scene.style, width, height);
        int left = Math.round(rect.left), top = Math.round(rect.top), right = Math.round(rect.right), bottom = Math.round(rect.bottom);
        video.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY));
        video.layout(left, top, right, bottom);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) { guarded(this::placeVideo); }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        guarded(this::syncVideo);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (video != null) {
            VideoView old = video;
            video = null;
            removeView(old);
        }
        lastFrame = null;
        lastFrameOf = null;
    }

    /** A video that cannot be set up leaves its still frame, rather than taking Kiosk Satellite down. */
    private static void guarded(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            android.util.Log.w("SharedAlbumScreensaver", "Could not show the video", failure);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // Animation stops while the screen is off or the screensaver is covered, and resumes where it should be.
        visible = visibility == VISIBLE;
        if (video != null) video.setWindowVisible(visible);
        if (visible) invalidate();
    }

    /** The caption of a video goes over it, once its child view has been drawn. */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        Native.Scene current = scene;
        if (failed || current == null || current.current == null || current.current.video == null) return;
        if (!current.current.caption.isEmpty()) {
            drawCaption(canvas, current.current, (int) Math.round(255 * faded(current, System.currentTimeMillis())), getWidth(), getHeight());
        }
        if (buttonShown()) drawButton(canvas);
        if (sliderShown()) drawSlider(canvas);
    }

    private boolean buttonShown() { return controls != null && video != null && video.audible(); }

    /** The slider shows above the button while the sound is on. */
    private boolean sliderShown() { return buttonShown() && video.sound(); }

    /** A hundredth of the screen's short side. */
    private float unit() { return Math.min(getWidth(), getHeight()) / 100f; }

    /** The sound button, bottom right: a speaker with waves, or crossed out while muted. */
    private void drawButton(Canvas canvas) {
        float unit = unit(), radius = BUTTON / 2 * unit;
        float x = getWidth() - 3 * unit - radius, y = getHeight() - 3 * unit - radius, s = radius / 12;
        buttonPaint.setColor(touch == Touch.BUTTON ? 0xB3000000 : 0x80000000);
        canvas.drawCircle(x, y, radius, buttonPaint);
        speaker.rewind();
        speaker.moveTo(x - 6.5f * s, y - 2 * s);
        speaker.lineTo(x - 4 * s, y - 2 * s);
        speaker.lineTo(x - 0.5f * s, y - 5.5f * s);
        speaker.lineTo(x - 0.5f * s, y + 5.5f * s);
        speaker.lineTo(x - 4 * s, y + 2 * s);
        speaker.lineTo(x - 6.5f * s, y + 2 * s);
        speaker.close();
        buttonPaint.setColor(Color.WHITE);
        canvas.drawPath(speaker, buttonPaint);
        wavePaint.setStrokeWidth(1.3f * s);
        if (video.sound() && screen.volume() > 0) {
            for (float r = 3; r <= 6; r += 3) {
                canvas.drawArc(x + (0.5f - r) * s, y - r * s, x + (0.5f + r) * s, y + r * s, -45, 90, false, wavePaint);
            }
        } else {
            canvas.drawLine(x + 2.5f * s, y - 2.2f * s, x + 6.9f * s, y + 2.2f * s, wavePaint);
            canvas.drawLine(x + 2.5f * s, y + 2.2f * s, x + 6.9f * s, y - 2.2f * s, wavePaint);
        }
    }

    /** Bottom of the slider's panel. */
    private float sliderBottom() { return getHeight() - (3 + BUTTON + GAP) * unit(); }

    /** A rounded panel as wide as the button, with a track filled up to the volume and a knob on it. */
    private void drawSlider(Canvas canvas) {
        float unit = unit(), radius = BUTTON / 2 * unit, x = getWidth() - 3 * unit - radius;
        float bottom = sliderBottom(), top = bottom - SLIDER * unit;
        buttonPaint.setColor(touch == Touch.SLIDER ? 0xB3000000 : 0x80000000);
        canvas.drawRoundRect(x - radius, top, x + radius, bottom, radius, radius, buttonPaint);
        float low = bottom - INSET * unit, high = top + INSET * unit, knob = low + (high - low) * screen.volume();
        wavePaint.setStrokeWidth(0.9f * unit);
        wavePaint.setAlpha(90);
        canvas.drawLine(x, low, x, high, wavePaint);
        wavePaint.setAlpha(255);
        canvas.drawLine(x, low, x, knob, wavePaint);
        buttonPaint.setColor(Color.WHITE);
        canvas.drawCircle(x, knob, 1.9f * unit, buttonPaint);
    }

    private boolean onSlider(MotionEvent event) {
        float unit = unit();
        return sliderShown() && event.getX() >= getWidth() - (BUTTON + 6) * unit && !onButton(event)
            && event.getY() >= sliderBottom() - (SLIDER + 3) * unit;
    }

    private void slide(MotionEvent event) {
        if (!sliderShown()) return;
        float unit = unit(), low = sliderBottom() - INSET * unit, length = (SLIDER - 2 * INSET) * unit;
        screen.setVolume((low - event.getY()) / length);
        video.setVolume(screen.volume());
    }

    /** A drag down to silence mutes, and the next unmute returns to the volume from before. */
    private void endSlide() {
        if (screen.volume() > 0) return;
        screen.setVolume(volumeBefore);
        if (video == null) return;
        video.setSound(false);
        video.setVolume(volumeBefore);
    }

    /** The button, and the corner around it, so that a near miss does not close the screensaver. */
    private boolean onButton(MotionEvent event) {
        float unit = unit();
        return buttonShown() && event.getX() >= getWidth() - (BUTTON + 6) * unit
            && event.getY() >= getHeight() - (3 + BUTTON + GAP / 2) * unit;
    }

    /**
     * A touch away from the sound controls: a swipe left shows the next photo and one right the previous, as on a
     * phone. Anything else closes the screensaver, except a sideways swipe too short to tell.
     */
    private void endTouch(MotionEvent event) {
        float dx = event.getX() - downX, dy = event.getY() - downY, unit = unit();
        boolean sideways = Math.abs(dx) > 1.5f * Math.abs(dy) && Math.abs(dx) > DRIFT * unit;
        if (!sideways) controls.close();
        else if (Math.abs(dx) >= SWIPE * unit) controls.step(dx < 0 ? 1 : -1);
    }

    /** With touches handed over, the button and the slider change the sound and the rest of the screen the photo. */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (controls == null) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                touch = onButton(event) ? Touch.BUTTON : onSlider(event) ? Touch.SLIDER : Touch.OUTSIDE;
                if (touch == Touch.SLIDER) {
                    volumeBefore = screen.volume();
                    slide(event);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touch == Touch.SLIDER) {
                    slide(event);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (touch == Touch.OUTSIDE) endTouch(event);
                else if (touch == Touch.BUTTON && onButton(event)) video.setSound(!video.sound());
                else if (touch == Touch.SLIDER) endSlide();
                touch = Touch.NONE;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (touch == Touch.SLIDER) endSlide();
                touch = Touch.NONE;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    /** How far the current photo has faded in, 0 to 1. */
    private static double faded(Native.Scene scene, long now) {
        double fadeMs = scene.style.crossfade ? scene.style.fadeSeconds * 1000 : 0;
        return scene.previous == null || fadeMs <= 0 ? 1 : clamp((now - scene.fadeStart) / fadeMs);
    }

    /**
     * Kiosk Satellite disables a plugin whose screensaver view throws, so a drawing failure shows black instead and is
     * logged once, keeping the slideshow and the plugin running.
     */
    @Override
    protected void onDraw(Canvas canvas) {
        try {
            draw(canvas, scene);
        } catch (RuntimeException failure) {
            canvas.drawColor(Color.BLACK);
            if (!failed) {
                failed = true;
                android.util.Log.w("SharedAlbumScreensaver", "Could not draw the slide", failure);
            }
        }
    }

    private void draw(Canvas canvas, Native.Scene current) {
        int width = getWidth(), height = getHeight();
        if (current == null || width == 0 || height == 0) {
            canvas.drawColor(Color.BLACK);
            return;
        }
        if (current.isMessage()) {
            canvas.drawColor(Color.BLACK);
            drawMessage(canvas, current, width, height);
            return;
        }
        Slides.Style style = current.style;
        int background = parse(style.background);
        canvas.drawColor(background);
        long now = System.currentTimeMillis();
        double shown = faded(current, now);
        boolean animating = false;
        if (current.previous != null && shown < 1) {
            drawLayer(canvas, current.previous, style, background, 255, now, width, height);
            animating = true;
        } else {
            lastFrame = null;
            lastFrameOf = null;
        }
        drawLayer(canvas, current.current, style, background, (int) Math.round(255 * shown), now, width, height);
        // Redraw each frame only while something moves: a fade, or a zoom that has not reached its end.
        if (style.zoom && current.current.video == null && now - current.current.start < zoomMillis(style)) animating = true;
        if (animating && visible) postInvalidateOnAnimation();
    }

    /** A photo zooms over its whole time on screen, including both fades, like the HTML renderer. */
    private static double zoomMillis(Slides.Style style) {
        return Math.max(1, (style.intervalSeconds + (style.crossfade ? style.fadeSeconds * 2 : 0)) * 1000);
    }

    private void drawLayer(Canvas canvas, Native.Layer layer, Slides.Style style, int background, int alpha,
                           long now, int width, int height) {
        Native.Picture picture = layer.picture;
        Bitmap bitmap = layer.video != null && layer.video == lastFrameOf && lastFrame != null ? lastFrame : picture.bitmap;
        if (bitmap == null || alpha <= 0) return;
        // Each photo brings its own background, so an incoming photo covers the previous one completely.
        fillPaint.setColor(background);
        fillPaint.setAlpha(alpha);
        canvas.drawRect(0, 0, width, height, fillPaint);
        if (layer.fit == Slides.Fit.BLUR && picture.blurred != null) {
            // The blurred copy covers the screen, enlarged a fifth so its soft edges stay out of view.
            cover(picture.blurred.getWidth(), picture.blurred.getHeight(), width, height, 50);
            canvas.save();
            canvas.scale(1.2f, 1.2f, width / 2f, height / 2f);
            blurPaint.setAlpha(alpha);
            canvas.drawBitmap(picture.blurred, null, rect, blurPaint);
            canvas.restore();
        }
        place(layer, style, width, height);
        canvas.save();
        // A video's still frame keeps still, so that the video starts exactly over it.
        if (style.zoom && layer.video == null) {
            float scale = (float) (1 + style.zoomAmount * clamp((now - layer.start) / zoomMillis(style)));
            canvas.scale(scale, scale, width * picture.originX / 100f, height * picture.originY / 100f);
        }
        photoPaint.setAlpha(alpha);
        canvas.drawBitmap(bitmap, null, rect, photoPaint);
        canvas.restore();
        // The current video's caption is drawn over the video instead.
        boolean overVideo = layer.video != null && scene != null && layer == scene.current;
        if (!layer.caption.isEmpty() && !overVideo) drawCaption(canvas, layer, alpha, width, height);
    }

    /** Sets rect to where the photo goes on screen. */
    private void place(Native.Layer layer, Slides.Style style, int width, int height) {
        Native.Picture picture = layer.picture;
        if (layer.fit == Slides.Fit.FILL) cover(picture.width, picture.height, width, height, style.focusY);
        else contain(picture.width, picture.height, width, height);
    }

    /** The photo scaled to cover the screen, cropped around focusY: 0 keeps the top, 50 the middle. */
    private void cover(int photoWidth, int photoHeight, int width, int height, int focusY) {
        float scale = Math.max((float) width / photoWidth, (float) height / photoHeight);
        float w = photoWidth * scale, h = photoHeight * scale;
        float left = (width - w) / 2, top = (height - h) * focusY / 100f;
        rect.set(left, top, left + w, top + h);
    }

    /** The whole photo, centered. */
    private void contain(int photoWidth, int photoHeight, int width, int height) {
        float scale = Math.min((float) width / photoWidth, (float) height / photoHeight);
        float w = photoWidth * scale, h = photoHeight * scale;
        float left = (width - w) / 2, top = (height - h) / 2;
        rect.set(left, top, left + w, top + h);
    }

    /** Bottom right, like the HTML renderer: 2.6% of the short side, 3% in from the edges, with a soft shadow. */
    private void drawCaption(Canvas canvas, Native.Layer layer, int alpha, int width, int height) {
        String caption = layer.caption;
        float unit = Math.min(width, height) / 100f;
        captionPaint.setTextSize(2.6f * unit);
        captionPaint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        captionPaint.setAlpha((int) (alpha * 0.85f));
        float textWidth = captionPaint.measureText(caption);
        // A video's caption leaves the corner to the sound button.
        float right = 3 * unit + (controls != null && layer.video != null ? (BUTTON + 2) * unit : 0);
        canvas.drawText(caption, width - right - textWidth, height - 3 * unit - captionPaint.descent(), captionPaint);
    }

    private void drawMessage(Canvas canvas, Native.Scene message, int width, int height) {
        float unit = Math.min(width, height) / 100f;
        int textWidth = Math.max(1, (int) (width * 0.8f));
        titlePaint.setTextSize(4 * unit);
        detailPaint.setTextSize(2.6f * unit);
        StaticLayout title = layout(message.title, titlePaint, textWidth);
        StaticLayout detail = message.detail.isEmpty() ? null : layout(message.detail, detailPaint, textWidth);
        float total = title.getHeight() + (detail == null ? 0 : 2 * unit + detail.getHeight());
        canvas.save();
        canvas.translate((width - textWidth) / 2f, (height - total) / 2);
        title.draw(canvas);
        if (detail != null) {
            canvas.translate(0, title.getHeight() + 2 * unit);
            detail.draw(canvas);
        }
        canvas.restore();
    }

    private static StaticLayout layout(String text, TextPaint paint, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0, 1.3f).build();
    }

    private static int parse(String color) {
        try {
            return Color.parseColor(color);
        } catch (IllegalArgumentException bad) {
            return Color.BLACK;
        }
    }

    private static double clamp(double value) { return Math.max(0, Math.min(1, value)); }

    /** Builds a view each time the screensaver shows and connects it to the plugin's scenes. */
    static final class Factory implements OverlayFactory {
        private final Native.Screen screen;

        private final Native.Controls controls;

        /** Controls are for a view that gets every touch, or null for one that gets none. */
        Factory(Native.Screen screen, Native.Controls controls) {
            this.screen = screen;
            this.controls = controls;
        }

        @Override public View create(Context context, KsTheme theme) {
            SlideshowView view = new SlideshowView(context, theme, screen, controls);
            screen.attach(view);
            return view;
        }

        @Override public void onThemeChanged(View view, KsTheme theme) {
            if (view instanceof SlideshowView) ((SlideshowView) view).setTheme(theme);
        }

        @Override public void onDestroy(View view) {
            if (view instanceof SlideshowView) screen.detach((SlideshowView) view);
        }
    }
}

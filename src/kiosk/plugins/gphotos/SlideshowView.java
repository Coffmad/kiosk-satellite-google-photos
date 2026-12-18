// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Draws native screensaver scenes: each photo filled or fitted, over its blurred copy or a plain color, slowly
 * zooming and fading in over the one before. Timing comes from the scene, so a view created halfway through a
 * photo, such as when the screensaver starts, shows it exactly as far along as it is.
 */
final class SlideshowView extends View implements Native.Display {
    private final Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint blurPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint();
    private final TextPaint captionPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint detailPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint datePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint albumPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Rect bounds = new android.graphics.Rect();
    private final TextPaint markerPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint weatherPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrimPaint = new Paint();
    private final RectF rect = new RectF();
    private Hud hud = Hud.NONE;
    // When the clock next needs drawing, so a stream of animation frames does not queue a redraw each.
    private long tickAt;
    private float scrimRadius;
    private KsTheme theme;
    private Native.Scene scene;
    private boolean visible;
    private boolean failed;

    SlideshowView(Context context, KsTheme theme) {
        super(context);
        this.theme = theme;
        // The blurred copy is darkened to half brightness, like the HTML renderer's brightness(.5).
        ColorMatrix darker = new ColorMatrix();
        darker.setScale(0.5f, 0.5f, 0.5f, 1f);
        blurPaint.setColorFilter(new ColorMatrixColorFilter(darker));
        captionPaint.setColor(Color.WHITE);
        titlePaint.setColor(0xFFEEEEEE);
        detailPaint.setColor(0xFFBBBBBB);
        timePaint.setColor(Color.WHITE);
        datePaint.setColor(Color.WHITE);
        albumPaint.setColor(Color.WHITE);
        markerPaint.setColor(Color.WHITE);
        weatherPaint.setColor(Color.WHITE);
        iconPaint.setColor(Color.WHITE);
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
        timePaint.setTypeface(theme.typeface(500));
        datePaint.setTypeface(theme.typeface(400));
        albumPaint.setTypeface(theme.typeface(500));
        markerPaint.setTypeface(theme.typeface(500));
        weatherPaint.setTypeface(theme.typeface(500));
    }

    /** From the worker thread. */
    @Override
    public void hud(Hud next) {
        post(() -> {
            hud = next;
            tickAt = 0;
            invalidate();
        });
    }

    /** From the worker thread. */
    @Override
    public void show(Native.Scene next) {
        post(() -> {
            scene = next;
            failed = false;
            invalidate();
        });
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // Animation stops while the screen is off or the screensaver is covered, and resumes where it should be.
        visible = visibility == VISIBLE;
        if (visible) invalidate();
    }

    /**
     * Kiosk Satellite disables a plugin whose screensaver view throws, so a drawing failure shows black instead and is
     * logged once, keeping the slideshow and the plugin running.
     */
    @Override
    protected void onDraw(Canvas canvas) {
        try {
            draw(canvas, scene);
            drawHud(canvas, getWidth(), getHeight());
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
        double fadeMs = style.crossfade ? style.fadeSeconds * 1000 : 0;
        double shown = current.previous == null || fadeMs <= 0 ? 1 : clamp((now - current.fadeStart) / fadeMs);
        boolean animating = false;
        if (current.previous != null && shown < 1) {
            drawLayer(canvas, current.previous, style, background, 255, now, width, height);
            animating = true;
        }
        drawLayer(canvas, current.current, style, background, (int) Math.round(255 * shown), now, width, height);
        // Redraw each frame only while something moves: a fade, or a zoom that has not reached its end.
        if (style.zoom && now - current.current.start < zoomMillis(style)) animating = true;
        if (animating && visible) postInvalidateOnAnimation();
    }

    /** A photo zooms over its whole time on screen, including both fades, like the HTML renderer. */
    private static double zoomMillis(Slides.Style style) {
        return Math.max(1, (style.intervalSeconds + (style.crossfade ? style.fadeSeconds * 2 : 0)) * 1000);
    }

    private void drawLayer(Canvas canvas, Native.Layer layer, Slides.Style style, int background, int alpha,
                           long now, int width, int height) {
        Native.Picture picture = layer.picture;
        if (picture.bitmap == null || alpha <= 0) return;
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
        if (layer.fit == Slides.Fit.FILL) cover(picture.width, picture.height, width, height, style.focusY);
        else contain(picture.width, picture.height, width, height);
        canvas.save();
        if (style.zoom) {
            float scale = (float) (1 + style.zoomAmount * clamp((now - layer.start) / zoomMillis(style)));
            canvas.scale(scale, scale, width * picture.originX / 100f, height * picture.originY / 100f);
        }
        photoPaint.setAlpha(alpha);
        canvas.drawBitmap(picture.bitmap, null, rect, photoPaint);
        canvas.restore();
        if (!layer.caption.isEmpty()) drawCaption(canvas, layer.caption, !layer.album.isEmpty(), alpha, width, height);
        if (!layer.album.isEmpty()) drawAlbum(canvas, layer.album, alpha, width, height);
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
    private void drawCaption(Canvas canvas, String caption, boolean albumBelow, int alpha, int width, int height) {
        float unit = Math.min(width, height) / 100f;
        captionPaint.setTextSize(2.6f * unit);
        captionPaint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        captionPaint.setAlpha((int) (alpha * 0.85f));
        float textWidth = captionPaint.measureText(caption);
        canvas.drawText(caption, width - 3 * unit - textWidth, height - 3 * unit - captionPaint.descent() - (albumBelow ? 3.8f * unit : 0), captionPaint);
    }

    /**
     * Lower left, like Google Home's clock: the date on top, the time large below it and the weather to the right of
     * the time, centered on its digits. A soft shadow and glow keep it readable on any photo. It does not fade with
     * the photos. The clock redraws itself each minute while on screen.
     */
    private void drawHud(Canvas canvas, int width, int height) {
        Hud current = hud;
        if (current.isEmpty() || width == 0 || height == 0) return;
        float unit = Math.min(width, height) / 100f;
        float margin = 3 * unit;
        long now = System.currentTimeMillis();
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        java.util.Locale locale = java.util.Locale.getDefault();

        // A dark glow from the corner keeps white text readable over bright photos.
        float radius = 52 * unit;
        if (radius != scrimRadius) {
            scrimRadius = radius;
            scrimPaint.setShader(new RadialGradient(0, height, radius, 0x73000000, 0x00000000, Shader.TileMode.CLAMP));
        }
        canvas.drawRect(0, height - radius, radius, height, scrimPaint);

        float bottom = height - margin;
        if (current.clock == 0) {
            // Weather alone sits in the corner on its own.
            drawWeather(canvas, current, margin, bottom - 1 * unit, unit);
            return;
        }
        String[] time = Hud.time(now, current.clock, zone, locale);
        timePaint.setTextSize(12 * unit);
        markerPaint.setTextSize(3.8f * unit);
        datePaint.setTextSize(3.8f * unit);
        for (Paint paint : new Paint[] {timePaint, markerPaint, datePaint}) paint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        // The digits' own height, so the date and the weather line up with them rather than with the font's spacing.
        timePaint.getTextBounds("0", 0, 1, bounds);
        float digits = bounds.height();
        float baseline = bottom - timePaint.descent();
        canvas.drawText(time[0], margin, baseline, timePaint);
        float right = margin + timePaint.measureText(time[0]);
        if (!time[1].isEmpty()) {
            canvas.drawText(time[1], right + 1 * unit, baseline, markerPaint);
            right += 1 * unit + markerPaint.measureText(time[1]);
        }
        canvas.drawText(Hud.date(now, zone, locale), margin, baseline - digits - 1.8f * unit, datePaint);
        // Bottom aligned: the icon and the temperature stand on the same line as the digits.
        if (current.hasWeather()) drawWeather(canvas, current, right + 3 * unit, baseline, unit);
        if (tickAt <= now) {
            long delay = Hud.untilNextMinute(now, zone);
            tickAt = now + delay;
            if (visible) postInvalidateDelayed(delay + 100);
        }
    }

    /** The condition's icon, or its name if KS has no such icon, then the temperature, all standing on a baseline. */
    private void drawWeather(Canvas canvas, Hud current, float left, float baseline, float unit) {
        float size = 6 * unit;
        weatherPaint.setTextSize(5 * unit);
        weatherPaint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        iconPaint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        float x = left;
        Path icon = current.icon.isEmpty() ? null : theme.iconPath(current.icon);
        if (icon != null) {
            canvas.save();
            // The icon's drawing stops a little short of its 24 unit box, so the box sits slightly low.
            canvas.translate(x, baseline - size + size * 0.1f);
            canvas.scale(size / 24f, size / 24f);
            canvas.drawPath(icon, iconPaint);
            canvas.restore();
            x += size + 1.2f * unit;
        } else if (!current.condition.isEmpty()) {
            canvas.drawText(current.condition, x, baseline, weatherPaint);
            x += weatherPaint.measureText(current.condition) + 1.6f * unit;
        }
        if (!current.temperature.isEmpty()) canvas.drawText(current.temperature, x, baseline, weatherPaint);
    }

    /**
     * The album's name, bottom right, on the bottom line, below the date caption (which moves up one line to make room).
     * Its width stops short of the clock and weather, and a longer name ends in an ellipsis, so the two never meet.
     */
    private void drawAlbum(Canvas canvas, String album, int alpha, int width, int height) {
        float unit = Math.min(width, height) / 100f;
        float margin = 3 * unit;
        float clear = hudRight(width, height);
        float left = clear > 0 ? clear + 4 * unit : margin;
        float available = width - margin - left;
        // Beside a wide clock on a narrow screen there may be no room worth using.
        if (available < 12 * unit) return;
        albumPaint.setTextSize(2.8f * unit);
        albumPaint.setShadowLayer(1.5f * unit, 0, 0, Color.BLACK);
        albumPaint.setAlpha((int) (alpha * 0.9f));
        CharSequence text = TextUtils.ellipsize(album, albumPaint, available, TextUtils.TruncateAt.END);
        float textWidth = albumPaint.measureText(text, 0, text.length());
        float baseline = height - 3 * unit - albumPaint.descent();
        canvas.drawText(text, 0, text.length(), width - margin - textWidth, baseline, albumPaint);
    }

    /** How far from the left edge the clock and weather reach, or 0 when none show. Measured the way drawHud draws them. */
    private float hudRight(int width, int height) {
        Hud current = hud;
        if (current.isEmpty()) return 0;
        float unit = Math.min(width, height) / 100f;
        float right = 3 * unit;
        if (current.clock == 0) return right + weatherWidth(current, unit);
        long now = System.currentTimeMillis();
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        java.util.Locale locale = java.util.Locale.getDefault();
        String[] time = Hud.time(now, current.clock, zone, locale);
        timePaint.setTextSize(12 * unit);
        markerPaint.setTextSize(3.8f * unit);
        datePaint.setTextSize(3.8f * unit);
        float clock = 3 * unit + timePaint.measureText(time[0]);
        if (!time[1].isEmpty()) clock += unit + markerPaint.measureText(time[1]);
        if (current.hasWeather()) clock += 3 * unit + weatherWidth(current, unit);
        return Math.max(clock, 3 * unit + datePaint.measureText(Hud.date(now, zone, locale)));
    }

    /** The width drawWeather uses: the icon, or the condition in words, then the temperature. */
    private float weatherWidth(Hud current, float unit) {
        weatherPaint.setTextSize(5 * unit);
        float size = 6 * unit, wide = 0;
        Path icon = current.icon.isEmpty() ? null : theme.iconPath(current.icon);
        if (icon != null) wide += size + 1.2f * unit;
        else if (!current.condition.isEmpty()) wide += weatherPaint.measureText(current.condition) + 1.6f * unit;
        if (!current.temperature.isEmpty()) wide += weatherPaint.measureText(current.temperature);
        return wide;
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

        Factory(Native.Screen screen) { this.screen = screen; }

        @Override public View create(Context context, KsTheme theme) {
            SlideshowView view = new SlideshowView(context, theme);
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

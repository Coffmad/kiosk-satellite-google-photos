// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.PluginHost;

/** The native screensaver: how the plugin chooses it, what it downloads and the scenes it hands to the views. */
public final class NativeTest {
    static final String SHORT = "https://photos.app.goo.gl/abc123";
    static final String LH3 = "https://lh3.googleusercontent.com/pw/";

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long end = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        check(condition.getAsBoolean(), message);
    }

    static String item(String id, int width, int height) {
        return "[\"" + id + "\",[\"" + LH3 + id + "\"," + width + "," + height + ",null,null,null,null,null,[null,null,1],[1000000]],"
            + "981173106000,\"exampleHash000\",3600000]";
    }

    static String video(String id, long ms) {
        String item = item(id, 1080, 1920);
        return item.substring(0, item.length() - 1) + ",{\"76647426\":[" + ms + ",null,1080,1920]}]";
    }

    /** A Google album of three photos whose downloads are far beyond the HTML page limit. */
    static final class FakeHttp implements Http {
        final List<String> requests = new CopyOnWriteArrayList<>();
        /** Far beyond an HTML page's limit unless a test lowers it. */
        int imageBytes = 900_000;
        /** Makes the second item a video of this length. */
        long videoMs = -1;
        @Override public Response request(String url, String body, String type, Map<String, String> headers, int max) {
            requests.add(url);
            if (url.equals(SHORT)) {
                String page = "<html><head><link rel=\"canonical\" href=\"https://photos.google.com/share/AF1QipAlbumIdentifier0123456789?key=Sharekey_0123-abc\">"
                    + "</head><script>AF_initDataCallback({data:[null,[" + item("AF1QipPhotoOne00000000", 4000, 3000) + ","
                    + (videoMs < 0 ? item("AF1QipPhotoTwo00000000", 3000, 4000) : video("AF1QipPhotoTwo00000000", videoMs)) + "," + item("AF1QipPhotoThree000000", 1920, 1080) + "]]});</script></html>";
                return new Response(200, "https://photos.google.com/share/AF1QipAlbumIdentifier0123456789?key=Sharekey_0123-abc",
                    page.getBytes(StandardCharsets.UTF_8));
            }
            if (url.startsWith("https://photos.google.com/_/PhotosUi/data/batchexecute")) return new Response(500, url, new byte[0]);
            if (url.startsWith(LH3)) {
                byte[] image = new byte[imageBytes];
                image[0] = (byte) 0xFF; image[1] = (byte) 0xD8;
                return new Response(200, url, image);
            }
            return new Response(404, url, new byte[0]);
        }
    }

    /** Stands in for Android's decoder, which cannot run off a device. */
    static final class FakeDecoder implements Native.Decoder {
        final List<String> calls = new CopyOnWriteArrayList<>();
        @Override public Native.Picture decode(byte[] image, int maxWidth, int maxHeight, Album.Photo photo, int originX, int originY) {
            calls.add(image.length + ":" + maxWidth + "x" + maxHeight);
            return new Native.Picture(null, null, photo, maxWidth, maxHeight, originX, originY);
        }
    }

    static class Host implements PluginHost {
        volatile OverlayFactory factory;
        volatile String nativeKey;
        final List<String> pages = new CopyOnWriteArrayList<>();
        volatile String status;
        volatile boolean active;
        @Override public void publishScreensaverView(String key, String title, OverlayFactory factory) {
            check(GooglePhotosPlugin.KEY.equals(key) && GooglePhotosPlugin.TITLE.equals(title), "Same key and title as the HTML renderer");
            this.nativeKey = key;
            this.factory = factory;
        }
        @Override public void publishScreensaver(String key, String title, String html) { pages.add(html); }
        @Override public void subscribe(String event) {}
        @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            if ("getDeviceInfo".equals(command)) {
                Map<String, Object> info = new HashMap<>();
                info.put("screenWidth", 2560); info.put("screenHeight", 1600);
                callback.onResult(true, info, null);
            } else callback.onResult(true, active, null);
        }
        @Override public void status(String message, boolean error) { status = message; }
        @Override public void showWindow(String title, String message, String buttonLabel) {}
        @Override public void hideWindow() {}
        @Override public void log(String message) {}
    }

    /** A Kiosk Satellite build from before native screensavers, whose interface lacks the method. */
    static final class OldHost extends Host {
        @Override public void publishScreensaverView(String key, String title, OverlayFactory factory) {
            throw new AbstractMethodError("publishScreensaverView");
        }
    }

    static Map<String, Object> settings(String links) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("albumLinks", links);
        settings.put("interval", 30);
        settings.put("transition", "Crossfade");
        settings.put("fadeSeconds", 1.5);
        settings.put("horizontalFit", GooglePhotosPlugin.FIT_FILL);
        settings.put("verticalFit", GooglePhotosPlugin.FIT_BLUR);
        settings.put("maxSize", "2560 px");
        settings.put("dateCaption", "Off");
        return settings;
    }

    /** Records scenes as a view would receive them. */
    static final class Recorder implements Native.Display {
        final List<Native.Scene> scenes = new CopyOnWriteArrayList<>();
        @Override public void show(Native.Scene scene) { scenes.add(scene); }
        Native.Scene last() { return scenes.isEmpty() ? null : scenes.get(scenes.size() - 1); }
    }

    public static void main(String[] args) throws Exception {
        java.util.Locale.setDefault(java.util.Locale.US);
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        nativeSlideshow();
        fallbackOnOlderHosts();
        videos();
        videoBuffer();
        touch();
        stepping();
        screenKeepsLatestScene();
        System.out.println("NativeTest passed");
    }

    /** The Screen inside the plugin, through the factory's constructor argument. */
    static Native.Screen screenOf(OverlayFactory factory) throws Exception {
        java.lang.reflect.Field field = SlideshowView.Factory.class.getDeclaredField("screen");
        field.setAccessible(true);
        return (Native.Screen) field.get(factory);
    }

    static void nativeSlideshow() throws Exception {
        FakeHttp http = new FakeHttp();
        FakeDecoder decoder = new FakeDecoder();
        Host host = new Host();
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new SourcesTest.FakeShrinker(), decoder);
        try {
            plugin.start(host, settings(SHORT));
            check(host.factory instanceof SlideshowView.Factory, "Native renderer published");
            Native.Screen screen = screenOf(host.factory);
            Recorder view = new Recorder();
            screen.attach(view);
            await(() -> view.last() != null && !view.last().isMessage(), "First photo shown natively");
            check(host.pages.isEmpty(), "No HTML page ever replaces the native renderer");
            check(view.scenes.get(0).isMessage() && "Loading photos...".equals(view.scenes.get(0).title), "Loading message first");

            Native.Scene first = view.last();
            check(first.previous == null && first.current.picture.photo != null, "First photo has nothing to fade from");
            // 900 KB downloads would not fit an HTML page. Natively they are decoded as they are, with no retries.
            check(decoder.calls.get(0).startsWith("900000:"), "Full download decoded: " + decoder.calls);
            for (String url : http.requests) {
                if (url.startsWith(LH3)) check(!url.contains("-l"), "Requested at the service's full quality: " + url);
                // The 4:3 photo fills the 2560x1600 screen, so it is requested to cover it.
                if (url.contains("PhotoOne")) check(url.endsWith("=w2560-h1920-rw"), "Cover size for a filled photo: " + url);
                if (url.contains("PhotoTwo")) check(url.endsWith("=w2560-h1600-rw"), "Screen size for a whole photo: " + url);
            }
            int lh3 = 0;
            for (String url : http.requests) if (url.startsWith(LH3)) lh3++;
            await(() -> decoder.calls.size() >= 2, "Next photo prefetched");
            check(lh3 <= 2, "One download per photo, no size retries: " + lh3);

            int before = view.scenes.size();
            plugin.execute("next", Collections.<String, Object>emptyMap());
            await(() -> view.scenes.size() > before, "Next photo");
            Native.Scene second = view.last();
            check(second.previous != null && second.previous.picture == first.current.picture, "Fades from the photo before");
            check(second.previous.start == first.current.start, "The previous photo keeps its zoom progress");
            check(second.fadeStart == second.current.start && second.current.start >= first.current.start, "Fade starts with the new photo");
            check(second.style.crossfade && second.style.fadeSeconds == 1.5, "Style carried in the scene");

            Map<String, Object> cut = settings(SHORT);
            cut.put("transition", "Cut");
            cut.put("horizontalFit", GooglePhotosPlugin.FIT_PLAIN);
            cut.put("verticalFit", GooglePhotosPlugin.FIT_PLAIN);
            int count = view.scenes.size();
            plugin.configure(cut);
            await(() -> view.scenes.size() > count, "Redrawn after a settings change");
            Native.Scene redrawn = view.last();
            check(redrawn.previous == null && redrawn.current.picture == second.current.picture, "Same photo redrawn");
            check(redrawn.current.start == second.current.start, "Redraw keeps the photo's zoom progress");
            check(redrawn.current.fit == Slides.Fit.PLAIN && !redrawn.style.crossfade, "New style applied");

            plugin.configure(settings(""));
            await(() -> view.last().isMessage() && view.last().detail.contains("Paste a shared album link"), "Setup message drawn natively");
            check(host.pages.isEmpty(), "Still no HTML pages");
        } finally {
            plugin.stop();
        }
    }

    /** Milliseconds until the plugin's next scheduled change. */
    static long next(GooglePhotosPlugin plugin) {
        try {
            java.lang.reflect.Field field = GooglePhotosPlugin.class.getDeclaredField("pending");
            field.setAccessible(true);
            synchronized (plugin) {
                java.util.concurrent.ScheduledFuture<?> pending = (java.util.concurrent.ScheduledFuture<?>) field.get(plugin);
                return pending == null || pending.isDone() ? -1 : pending.getDelay(java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        } catch (ReflectiveOperationException broken) {
            throw new AssertionError(broken);
        }
    }

    static boolean near(long value, long expected) { return value > expected - 3_000 && value <= expected; }

    static void videos() throws Exception {
        FakeHttp http = new FakeHttp();
        http.videoMs = 40_000;
        Host host = new Host();
        host.active = true;
        Map<String, Object> settings = settings(SHORT);
        settings.put("order", "Album order");
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new SourcesTest.FakeShrinker(), new FakeDecoder());
        try {
            plugin.start(host, settings);
            Recorder view = new Recorder();
            screenOf(host.factory).attach(view);
            await(() -> view.last() != null && !view.last().isMessage() && near(next(plugin), 30_000), "Photo first, for the photo time");
            check(view.last().current.video == null, "A photo has no video");
            check(host.status.startsWith("2 photos and 1 video from 1 album"), "Status: " + host.status);

            plugin.execute("next", Collections.<String, Object>emptyMap());
            await(() -> view.last().current.video != null, "Video shown");
            Native.Video video = view.last().current.video;
            check(!video.sound && video.urls[0].endsWith("PhotoTwo00000000=m22"), "Muted 720p stream");
            await(() -> near(next(plugin), 60_000), "Its length plus time to load: " + next(plugin));
            video.listener.started(video);
            check(near(next(plugin), 60_000), "Its length plus slack once started");

            settings.put("videoMaxSeconds", 20);
            settings.put("dateCaption", "Full date");
            plugin.configure(settings);
            await(() -> !view.last().current.caption.isEmpty() && near(next(plugin), 20_000), "A shorter limit counts from the start: " + next(plugin));
            check(view.last().current.video == video, "A settings change does not restart the video");
            // Only the caption changes, a while into the video. The video still stops when it would have.
            Thread.sleep(4_000);
            settings.put("dateCaption", "Off");
            plugin.configure(settings);
            await(() -> view.last().current.caption.isEmpty() && next(plugin) > 0, "Caption off");
            Thread.sleep(100);
            check(next(plugin) > 12_000 && next(plugin) < 16_500, "A display change keeps the video's deadline: " + next(plugin));

            video.listener.failed(video);
            check(next(plugin) > 20_000 && next(plugin) < 26_500, "A video that fails stays as long as a photo: " + next(plugin));
            video.listener.ended(video);
            await(() -> view.last().current.picture.photo.id.equals("AF1QipPhotoThree000000"), "The end moves on");
            check(view.last().previous.video == video && view.last().current.video == null, "Fades from the video to the photo");
            await(() -> near(next(plugin), 30_000), "Back to the photo time");
            video.listener.ended(video);
            check(near(next(plugin), 30_000), "A late report from an old video is ignored");

            settings.put("videos", GooglePhotosPlugin.VIDEO_SKIP);
            plugin.configure(settings);
            await(() -> host.status.startsWith("2 photos from"), "Videos skipped: " + host.status);
            settings.put("videos", GooglePhotosPlugin.VIDEO_STILL);
            plugin.configure(settings);
            await(() -> host.status.startsWith("2 photos and 1 video"), "Videos listed again");
            for (int i = 0; i < 3; i++) {
                int count = view.scenes.size();
                plugin.execute("next", Collections.<String, Object>emptyMap());
                await(() -> view.scenes.size() > count, "Next");
                check(view.last().current.video == null, "Only a still frame");
            }
        } finally {
            plugin.stop();
        }
    }

    /** Parts arrive in order ahead of the player, dropped ones are asked for again, and the memory stays bounded. */
    static void videoBuffer() throws Exception {
        int size = 20 * VideoBuffer.PART + 1234;
        List<Long> asked = new CopyOnWriteArrayList<>();
        class Fake implements VideoBuffer.Fetcher {
            volatile int drops;
            volatile boolean aborted;
            @Override public byte[] fetch(long start, long[] total) throws IOException {
                asked.add(start / VideoBuffer.PART);
                if (drops > 0) { drops--; throw new IOException("Dropped"); }
                total[0] = size;
                byte[] bytes = new byte[(int) Math.min(VideoBuffer.PART, size - start)];
                for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) ((start + i) * 31 >> 7);
                return bytes;
            }
            @Override public void abort() { aborted = true; }
        }
        Fake fake = new Fake();
        fake.drops = 2;
        VideoBuffer buffer = new VideoBuffer(fake, 1);
        List<String> ready = new CopyOnWriteArrayList<>();
        buffer.open(error -> ready.add(String.valueOf(error)));
        await(() -> asked.size() == 11, "Two drops, then nine parts ahead: " + asked);
        Thread.sleep(50);
        check(asked.size() == 11 && buffer.size() == size, "Waits for the player before going on: " + asked);
        check(ready.equals(Collections.singletonList("null")), "Ready once: " + ready);
        fake.drops = 3;
        byte[] chunk = new byte[70_000];
        long position = 0;
        for (int n; (n = buffer.read(position, chunk, 0, chunk.length)) > 0; position += n) {
            for (int i = 0; i < n; i += 997) check(chunk[i] == (byte) ((position + i) * 31 >> 7), "Right bytes at " + (position + i));
        }
        check(position == size, "Read to the end despite drops: " + position);
        check(asked.size() == 21 + 5, "Each part downloaded once: " + asked.size());
        buffer.close();
        check(fake.aborted, "Closing stops the download");
        try { buffer.read(0, chunk, 0, 1); throw new AssertionError("Read after close"); } catch (IOException expected) {}

        // The player keeps going back to the index at the start of the file while it plays.
        asked.clear();
        VideoBuffer indexed = new VideoBuffer(new Fake(), 1);
        indexed.open(error -> {});
        for (long at = 0; at < size; at += VideoBuffer.PART / 2) {
            check(indexed.read(at, chunk, 0, 100) > 0 && indexed.read(500, chunk, 0, 100) == 100, "Data and index at " + at);
        }
        indexed.close();
        check(asked.size() == 21, "Going back to the index downloads nothing twice: " + asked.size());

        Fake dead = new Fake();
        dead.drops = 1000;
        VideoBuffer broken = new VideoBuffer(dead, 1);
        List<String> result = new CopyOnWriteArrayList<>();
        broken.open(error -> result.add(error.getMessage()));
        await(() -> result.equals(Collections.singletonList("Dropped")), "Gives up after a few tries");
        try { broken.read(0, chunk, 0, 1); throw new AssertionError("Read from a failed download"); } catch (IOException expected) {}
    }

    /** A host that hands touches over gets a view that closes the screensaver itself. Others keep the touches. */
    static void touch() throws Exception {
        List<String> commands = new CopyOnWriteArrayList<>();
        Host host = new Host() {
            @Override public void publishScreensaverView(String key, String title, OverlayFactory factory, boolean touch, boolean alarms, boolean closes) {
                check(touch && !alarms && closes, "Every touch, no alarms");
                publishScreensaverView(key, title, factory);
            }
            @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
                commands.add(command);
                super.executeCommand(command, arguments, callback);
            }
        };
        java.lang.reflect.Field field = SlideshowView.Factory.class.getDeclaredField("controls");
        field.setAccessible(true);
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(new FakeHttp(), new SourcesTest.FakeShrinker(), new FakeDecoder());
        try {
            plugin.start(host, settings(SHORT));
            ((Native.Controls) field.get(host.factory)).close();
            check(commands.contains("stopScreensaver"), "A touch closes the screensaver: " + commands);
        } finally {
            plugin.stop();
        }
        Host older = new Host();
        plugin = new GooglePhotosPlugin(new FakeHttp(), new SourcesTest.FakeShrinker(), new FakeDecoder());
        try {
            plugin.start(older, settings(SHORT));
            check(older.factory != null && field.get(older.factory) == null, "No touches on an older host");
        } finally {
            plugin.stop();
        }
    }

    static String shownId(Recorder view) {
        Native.Scene scene = view.last();
        return scene == null || scene.isMessage() ? "" : scene.current.picture.photo.id;
    }

    /** Going back returns through the photos shown, also in shuffle order, and forward again before new ones. */
    static void stepping() throws Exception {
        FakeHttp http = new FakeHttp();
        List<String> subscriptions = new CopyOnWriteArrayList<>();
        Host slides = new Host() {
            @Override public void subscribe(String event) { subscriptions.add(event); }
        };
        slides.active = true;
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new SourcesTest.FakeShrinker(), new FakeDecoder());
        Map<String, Object> none = Collections.emptyMap();
        try {
            plugin.start(slides, settings(SHORT));
            check(subscriptions.contains("screensaver.slide"), "Follows Home Assistant's slide buttons");
            Recorder view = new Recorder();
            screenOf(slides.factory).attach(view);
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                await(() -> !shownId(view).isEmpty() && !seen.contains(shownId(view)), "A new photo each time: " + seen);
                seen.add(shownId(view));
                if (i < 2) plugin.execute("next", none);
            }
            // The prefetch after the last photo is over once the timer runs again.
            await(() -> near(next(plugin), 30_000), "Settled");
            int downloads = 0;
            for (String url : http.requests) if (url.startsWith(LH3)) downloads++;
            int before = downloads;
            plugin.execute("previous", none);
            await(() -> shownId(view).equals(seen.get(1)), "Back one");
            check(view.last().previous.picture.photo.id.equals(seen.get(2)), "Fades from the photo left");
            await(() -> near(next(plugin), 30_000), "The full time again");
            plugin.onEvent("ks.screensaver.slide", Collections.<String, Object>singletonMap("direction", "next"));
            await(() -> shownId(view).equals(seen.get(2)), "Forward to the same photo");
            int after = 0;
            for (String url : http.requests) if (url.startsWith(LH3)) after++;
            check(after == before, "Flipping between two photos downloads nothing: " + before + " to " + after);
            plugin.onEvent("ks.screensaver.slide", Collections.<String, Object>singletonMap("direction", "previous"));
            plugin.onEvent("ks.screensaver.slide", Collections.<String, Object>singletonMap("direction", "previous"));
            await(() -> shownId(view).equals(seen.get(0)), "Two quick steps back");
            await(() -> next(plugin) > 0, "Settled at the oldest");
            plugin.execute("previous", none);
            Thread.sleep(200);
            check(shownId(view).equals(seen.get(0)), "Nothing before the first photo");
            check(next(plugin) > 0, "The slideshow goes on");
            plugin.execute("next", none);
            await(() -> shownId(view).equals(seen.get(1)), "Forward through the ones already seen");
        } finally {
            plugin.stop();
        }
    }

    static void fallbackOnOlderHosts() throws Exception {
        FakeHttp http = new FakeHttp();
        http.imageBytes = 50_000;
        FakeDecoder decoder = new FakeDecoder();
        OldHost host = new OldHost();
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new SourcesTest.FakeShrinker(), decoder);
        try {
            plugin.start(host, settings(SHORT));
            await(() -> !host.pages.isEmpty() && host.pages.get(host.pages.size() - 1).contains("data:image"), "HTML slideshow on an older host");
            check(decoder.calls.isEmpty(), "No native decoding on an older host");
        } finally {
            plugin.stop();
        }
    }

    static void screenKeepsLatestScene() {
        Native.Screen screen = new Native.Screen();
        screen.show(Native.Scene.message("One", ""));
        screen.show(Native.Scene.message("Two", "detail"));
        Recorder late = new Recorder();
        screen.attach(late);
        check(late.scenes.size() == 1 && "Two".equals(late.last().title), "A view created later gets the latest scene at once");
        screen.show(Native.Scene.message("Three", ""));
        check(late.scenes.size() == 2, "Attached views get new scenes");
        screen.detach(late);
        screen.show(Native.Scene.message("Four", ""));
        check(late.scenes.size() == 2 && screen.displays() == 0, "Destroyed views get nothing more");
        check(screen.volume() == 0.5f, "Half volume at first");
        screen.setVolume(1.7f);
        check(screen.volume() == 1, "A drag past the top is full volume");
        screen.setVolume(-3);
        check(screen.volume() == 0 && Native.gain(0) == 0 && Native.gain(1) == 1, "A drag past the bottom is silence");

        Album.Photo photo = new Album.Photo("p", LH3 + "p", 100, 100, 0);
        Native.Picture a = new Native.Picture(null, null, photo, 100, 100, 50, 50);
        Native.Layer previous = new Native.Layer(a, Slides.Fit.FILL, "", 1);
        Native.Layer current = new Native.Layer(a, Slides.Fit.BLUR, null, 2);
        Slides.Style cut = new Slides.Style(false, 1.5, false, 0.1, 30, 50, "#000000");
        check(Native.Scene.photo(previous, current, 2, cut).previous == null, "Cut drops the previous photo");
        check("".equals(current.caption), "No caption is an empty caption");
    }
}

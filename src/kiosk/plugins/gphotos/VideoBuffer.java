// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * Downloads a video a few parts ahead of the player. Google sends a whole file at about twice its playing speed and
 * drops some connections halfway, which makes a plain stream stutter or end early. Parts arrive at full speed, and
 * a dropped one is simply asked for again. Holds about a dozen parts in memory and nothing on storage.
 */
final class VideoBuffer implements Closeable {
    static final int PART = 1024 * 1024;
    private static final int AHEAD = 8;
    /** Parts kept behind the player, whose sound and picture read from slightly different places. */
    private static final int BEHIND = 2;
    private static final int ATTEMPTS = 5;

    /** Gets one part of the file. Runs on the buffer's own thread, while abort can come from any. */
    interface Fetcher {
        /** The bytes from start up to PART of them, with the whole file's size in total[0]. */
        byte[] fetch(long start, long[] total) throws IOException;
        void abort();
    }

    private final Fetcher fetcher;
    private final long retryMs;
    private final Map<Long, byte[]> parts = new HashMap<>();
    private long size = -1;
    private long wanted;
    private boolean closed;
    private IOException failure;

    VideoBuffer(String url) { this(new HttpFetcher(url), 500); }

    VideoBuffer(Fetcher fetcher, long retryMs) {
        this.fetcher = fetcher;
        this.retryMs = retryMs;
    }

    /** Starts downloading. Ready runs on the buffer's thread once playing can start, or with the error if it cannot. */
    void open(java.util.function.Consumer<IOException> ready) {
        Thread thread = new Thread(() -> download(ready), "shared-album-video");
        thread.setDaemon(true);
        thread.start();
    }

    private void download(java.util.function.Consumer<IOException> ready) {
        boolean announced = false;
        try {
            while (true) {
                long part;
                synchronized (this) {
                    while (!closed && (part = missing()) < 0) wait();
                    if (closed) return;
                    part = missing();
                }
                long[] total = new long[1];
                byte[] bytes = fetch(part, total);
                synchronized (this) {
                    if (closed) return;
                    size = total[0];
                    parts.put(part, bytes);
                    // The first part stays: it holds the file's index, which the player returns to all along.
                    parts.keySet().removeIf(old -> old != 0 && (old < wanted - BEHIND || old > wanted + AHEAD));
                    notifyAll();
                }
                if (!announced) {
                    announced = true;
                    ready.accept(null);
                }
            }
        } catch (InterruptedException stopped) {
            close();
        } catch (IOException | RuntimeException | OutOfMemoryError broken) {
            IOException error = broken instanceof IOException ? (IOException) broken : new IOException("Video download failed", broken);
            synchronized (this) {
                if (closed) return;
                failure = error;
                notifyAll();
            }
            if (!announced) ready.accept(error);
        }
    }

    /** The first part to download next, or -1 when enough is held. */
    private long missing() {
        for (long part = wanted; part <= wanted + AHEAD; part++) {
            if (size >= 0 && part * PART >= size) return -1;
            if (!parts.containsKey(part)) return part;
        }
        return -1;
    }

    private byte[] fetch(long part, long[] total) throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                byte[] bytes = fetcher.fetch(part * PART, total);
                if (total[0] <= 0 || bytes.length != Math.min(PART, total[0] - part * PART)) throw new IOException("Incomplete video part");
                return bytes;
            } catch (IOException failed) {
                synchronized (this) {
                    if (closed || attempt >= ATTEMPTS) throw failed;
                    wait(retryMs * attempt);
                    if (closed) throw failed;
                }
            }
        }
    }

    /** Waits for the bytes at position. Returns how many were copied, or -1 at the end of the file. */
    synchronized int read(long position, byte[] target, int offset, int count) throws IOException {
        if (count == 0) return 0;
        long part = position / PART;
        while (true) {
            if (closed) throw new IOException("Video closed");
            if (size >= 0 && position >= size) return -1;
            byte[] bytes = parts.get(part);
            // A look at the index does not move the download away from where the video plays.
            if (part != wanted && !(part == 0 && bytes != null)) {
                wanted = part;
                notifyAll();
            }
            if (bytes != null) {
                int from = (int) (position - part * PART), length = Math.min(count, bytes.length - from);
                System.arraycopy(bytes, from, target, offset, length);
                return length;
            }
            // What is already held still plays after a failure.
            if (failure != null) throw failure;
            try {
                wait();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted", stopped);
            }
        }
    }

    synchronized long size() { return size; }

    /** Frees the memory and wakes a waiting player. Safe to call more than once. */
    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            parts.clear();
            notifyAll();
        }
        fetcher.abort();
    }

    /** Range requests to the address a video redirects to, which is looked up again when it stops working. */
    private static final class HttpFetcher implements Fetcher {
        private final String url;
        private String direct;
        private volatile HttpURLConnection active;

        HttpFetcher(String url) { this.url = url; }

        @Override public byte[] fetch(long start, long[] total) throws IOException {
            HttpURLConnection connection = (HttpURLConnection) new URL(direct != null ? direct : url).openConnection();
            active = connection;
            boolean done = false;
            try {
                connection.setConnectTimeout(8_000);
                connection.setReadTimeout(8_000);
                connection.setRequestProperty("Range", "bytes=" + start + "-" + (start + PART - 1));
                // Ranges are of the file itself, so it must not arrive compressed.
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                String range = connection.getHeaderField("Content-Range");
                if (status != 206 || range == null) throw new IOException("Video download returned HTTP " + status);
                try {
                    total[0] = Long.parseLong(range.substring(range.indexOf('/') + 1).trim());
                } catch (NumberFormatException unknown) {
                    throw new IOException("Video size unknown");
                }
                byte[] bytes = new byte[(int) Math.max(0, Math.min(PART, total[0] - start))];
                try (InputStream in = connection.getInputStream()) {
                    for (int filled = 0; filled < bytes.length; ) {
                        int n = in.read(bytes, filled, bytes.length - filled);
                        if (n < 0) throw new IOException("Video connection closed early");
                        filled += n;
                    }
                }
                direct = connection.getURL().toString();
                done = true;
                return bytes;
            } finally {
                active = null;
                // A connection that worked is kept for the next part.
                if (!done) {
                    direct = null;
                    connection.disconnect();
                }
            }
        }

        @Override public void abort() {
            HttpURLConnection connection = active;
            if (connection == null) return;
            // Closing a socket is network work, which Android refuses on the main thread.
            Thread thread = new Thread(connection::disconnect, "shared-album-video-abort");
            thread.setDaemon(true);
            thread.start();
        }
    }
}

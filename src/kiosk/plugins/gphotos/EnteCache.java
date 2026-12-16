// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Photos already downloaded, decrypted and shrunk to the screen, kept in a folder so they download once instead of
 * each time the slideshow comes round. Ente only offers a small thumbnail or the whole original, so without this a
 * photo of several megabytes downloads again at every pass. The oldest are removed when the folder passes its limit.
 * Every failure is ignored: the photo is then simply downloaded again. Worker thread only.
 */
final class EnteCache {
    private static final String SUFFIX = ".jpg";
    private final File dir;
    private final long maxBytes;

    EnteCache(File dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = maxBytes;
    }

    /** The file name for a photo at a size. Null unless the ID is plain digits, so a name cannot escape the folder. */
    static String key(String photoId, int width, int height) {
        if (!photoId.startsWith("en:") || !photoId.substring(3).matches("[0-9]{1,20}")) return null;
        return "en-" + photoId.substring(3) + "-" + width + "x" + height;
    }

    /** The stored photo, or null. Reading it counts as use, so it outlasts photos nobody shows. */
    byte[] get(String key) {
        if (key == null) return null;
        File file = new File(dir, key + SUFFIX);
        if (!file.isFile()) return null;
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length(), 8L * 1024 * 1024));
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            file.setLastModified(System.currentTimeMillis());
            return out.size() == 0 ? null : out.toByteArray();
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    void put(String key, byte[] bytes) {
        if (key == null || bytes.length == 0 || bytes.length > maxBytes) return;
        File temp = new File(dir, key + ".tmp");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(bytes);
            }
            // A half-written file is never mistaken for a photo.
            if (!temp.renameTo(new File(dir, key + SUFFIX))) temp.delete();
            trim();
        } catch (IOException | RuntimeException failed) {
            temp.delete();
        }
    }

    /** Removes the oldest photos until the folder fits its limit. */
    private void trim() {
        File[] files = dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File file : files) total += file.length();
        if (total <= maxBytes) return;
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
        });
        for (File file : files) {
            if (total <= maxBytes) break;
            total -= file.length();
            file.delete();
        }
    }

    /** Removes every stored photo, such as when the person turns the cache off. */
    static void clear(File dir) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return;
        for (File file : files) if (file.getName().startsWith("en-")) file.delete();
    }
}

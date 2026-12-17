// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads an Ente Photos public album, the link that looks like https://albums.ente.com/?t=TOKEN#KEY. Ente
 * encrypts photos end to end, so the link carries two secrets. The token, sent to Ente as a header, lets the
 * server hand over the album's encrypted file list and encrypted photos. The key, which sits after the # and so
 * never reaches any server, decrypts them here on the device. This is the same protocol Ente's own album page
 * uses. It is not a documented API and can change without notice. Ente's hosted service only, not self-hosted. 
 * Custom domains work, since they only front Ente's album page.
 *
 * Ente keeps a small JPEG thumbnail of every photo and the original file. The original is used when it is a
 * plain image of a sensible size, otherwise the thumbnail.
 */
final class Ente {
    private static final String API = "https://api.ente.com";
    private static final String FILES = "https://public-albums.ente.com";
    /** The longest side of Ente's thumbnails. A screen this small or smaller does not need the original. */
    static final int THUMBNAIL_SIDE = 720;
    /** Originals above this many encrypted bytes are not downloaded, so decrypting one cannot exhaust memory. */
    static final long MAX_ORIGINAL_BYTES = 24L * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 32 * 1024 * 1024;
    private static final int MAX_PAGES = 100;
    private static final String TOKEN_HEADER = "X-Auth-Access-Token";
    private static final String DEVICE_HEADER = "X-Auth-Link-Device-Token";
    private static final String[] ORIGINAL_TYPES = {"jpg", "jpeg", "png", "webp"};

    private final Http http;
    /** Ente counts the devices that open a link. The token it hands back keeps this one counted once. */
    private final Map<String, String> deviceTokens = new HashMap<>();

    Ente(Http http) { this.http = http; }

    /** An album link's two secrets. */
    static final class Link {
        final String token;
        final byte[] key;

        Link(String token, byte[] key) {
            this.token = token;
            this.key = key;
        }
    }

    static boolean handles(String host) { return host.equals("albums.ente.com") || host.equals("albums.ente.io"); }

    /**
     * Whether a link on some other host is an Ente album on a custom domain, which Ente serves for paying
     * customers. Those links have the same shape: ?t=TOKEN and then the key after the #. The data still comes
     * from Ente's own servers, which know the token. The token must be in ?t=, since a bare path is too common.
     */
    static boolean looksLike(String link) {
        try {
            URI uri = new URI(link);
            return !parameter(uri, "t").isEmpty() && parts(link) != null;
        } catch (URISyntaxException | IllegalArgumentException no) {
            return false;
        }
    }

    /** The token and key in an album link. Throws IllegalArgumentException, saying what to paste instead. */
    static Link parts(String link) {
        String help = "For Ente, open the shared album in a browser and paste its full link, including the part after the #, "
            + "such as https://albums.ente.com/?t=TOKEN#KEY";
        URI uri;
        try {
            uri = new URI(link);
        } catch (URISyntaxException bad) {
            throw new IllegalArgumentException(help);
        }
        String token = parameter(uri, "t");
        if (token.isEmpty()) {
            String path = uri.getPath() == null ? "" : uri.getPath();
            for (String segment : path.split("/")) {
                if (!segment.isEmpty()) {
                    token = segment;
                    break;
                }
            }
        }
        String fragment = uri.getRawFragment() == null ? "" : uri.getRawFragment();
        if (!token.matches("[A-Za-z0-9_-]{4,64}") || fragment.isEmpty()) throw new IllegalArgumentException(help);
        byte[] key;
        try {
            // Base58 for current links, 64 hex digits for older ones.
            key = fragment.length() < 50 ? EnteCrypto.base58(fragment) : EnteCrypto.hex(fragment);
        } catch (IllegalArgumentException bad) {
            throw new IllegalArgumentException("That Ente link's key, the part after the #, is damaged. Copy the whole link again");
        }
        if (key.length != EnteCrypto.KEY_BYTES) {
            throw new IllegalArgumentException("That Ente link's key, the part after the #, is incomplete. Copy the whole link again");
        }
        return new Link(token, key);
    }

    /** Every photo in the album, newest first as Ente shows them. Videos are left out. */
    List<Album.Photo> load(String link) throws IOException {
        Link album = parts(link);
        Map<String, String> headers = headers(album.token);
        Http.Response info = http.request(API + "/public-collection/info", null, null, headers, MAX_JSON_BYTES);
        check(info, "album");
        remember(album.token, info);
        headers = headers(album.token);
        Map<?, ?> collection = OneDrive.map(json(info).get("collection"));
        // A wrong key fails here, with a clearer message than a list of photos that will not open.
        String encryptedName = OneDrive.string(collection.get("encryptedName"));
        String albumName = OneDrive.string(collection.get("name"));
        if (!encryptedName.isEmpty()) {
            try {
                byte[] name = EnteCrypto.secretboxOpen(EnteCrypto.base64(encryptedName), EnteCrypto.base64(OneDrive.string(collection.get("nameDecryptionNonce"))), album.key);
                albumName = new String(name, java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException | IllegalArgumentException wrong) {
                throw new IOException("The key in that Ente link does not match the album. Copy the whole link again, including the part after the #");
            }
        }

        Map<Long, Album.Photo> files = new LinkedHashMap<>();
        long since = 0;
        int failed = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted");
            Http.Response diff = http.request(API + "/public-collection/diff?sinceTime=" + since, null, null, headers, MAX_JSON_BYTES);
            check(diff, "album");
            remember(album.token, diff);
            Map<?, ?> reply = json(diff);
            long latest = since;
            Object list = reply.get("diff");
            if (list instanceof List) {
                for (Object entry : (List<?>) list) {
                    Map<?, ?> file = OneDrive.map(entry);
                    long id = number(file.get("id"));
                    latest = Math.max(latest, number(file.get("updationTime")));
                    if (Boolean.TRUE.equals(file.get("isDeleted"))) {
                        files.remove(id);
                        continue;
                    }
                    try {
                        Album.Photo photo = photo(file, album, albumName.trim());
                        if (photo == null) files.remove(id);
                        else files.put(id, photo);
                    } catch (IOException | IllegalArgumentException | ClassCastException unreadable) {
                        // One file that will not open should not hide the rest.
                        failed++;
                    }
                }
            }
            // Files arrive oldest change first, in pages. Stop when there is no more or no progress.
            if (!Boolean.TRUE.equals(reply.get("hasMore")) || latest <= since) break;
            since = latest;
        }
        if (files.isEmpty()) {
            throw new IOException(failed > 0 ? "None of the photos in that Ente album could be opened"
                : "No photos found in that Ente album");
        }
        List<Album.Photo> photos = new ArrayList<>(files.values());
        Collections.sort(photos, new java.util.Comparator<Album.Photo>() {
            @Override public int compare(Album.Photo a, Album.Photo b) { return a.taken == b.taken ? 0 : a.taken < b.taken ? 1 : -1; }
        });
        return photos;
    }

    /** A photo from a file entry. Null for videos. Throws when the entry cannot be decrypted. */
    private static Album.Photo photo(Map<?, ?> file, Link album, String albumName) throws IOException {
        byte[] key = EnteCrypto.secretboxOpen(EnteCrypto.base64(OneDrive.string(file.get("encryptedKey"))),
            EnteCrypto.base64(OneDrive.string(file.get("keyDecryptionNonce"))), album.key);
        Map<?, ?> metadata = decryptJson(OneDrive.map(file.get("metadata")), "encryptedData", "decryptionHeader", key);
        int type = (int) number(metadata.get("fileType"));
        // 0 is a photo, 1 a video and 2 a live photo, which Ente stores as a zip of a photo and a video.
        if (type == 1) return null;
        Map<?, ?> shown = Collections.emptyMap();
        Map<?, ?> publicMetadata = OneDrive.map(file.get("pubMagicMetadata"));
        if (!publicMetadata.isEmpty()) {
            try {
                shown = decryptJson(publicMetadata, "data", "header", key);
            } catch (IOException | IllegalArgumentException optional) {
                // Only the size and edited date live here. The photo is still usable without them.
            }
        }
        long taken = number(shown.get("editedTime")) > 0 ? number(shown.get("editedTime")) : number(metadata.get("creationTime"));
        long originalSize = number(OneDrive.map(file.get("info")).get("fileSize"));
        String extension = extension(OneDrive.string(metadata.get("title")));
        boolean original = type == 0 && originalSize > 0 && originalSize <= MAX_ORIGINAL_BYTES && isOriginalType(extension);
        String asset = Slides.base64(key) + " " + OneDrive.string(OneDrive.map(file.get("file")).get("decryptionHeader")) + " "
            + OneDrive.string(OneDrive.map(file.get("thumbnail")).get("decryptionHeader")) + " " + (original ? "1" : "0");
        long id = number(file.get("id"));
        // Ente times are microseconds.
        return new Album.Photo(Album.Source.ENTE, "en:" + id, album.token, asset,
            (int) number(shown.get("w")), (int) number(shown.get("h")), taken / 1000, albumName);
    }

    /**
     * The photo, decrypted: the original when this screen needs more than the thumbnail and Ente allows it,
     * otherwise the thumbnail. The caller shrinks it to fit.
     */
    byte[] fetch(Album.Photo photo, int width, int height) throws IOException {
        String[] parts = photo.asset.split(" ");
        if (parts.length != 4) throw new IOException("Unreadable Ente photo");
        byte[] key = EnteCrypto.base64(parts[0]);
        String id = photo.id.substring(3);
        if ("1".equals(parts[3]) && Math.max(width, height) > THUMBNAIL_SIDE) {
            try {
                return decrypt(download("download", id, photo.url, (int) MAX_ORIGINAL_BYTES + 1024 * 1024), parts[1], key, EnteCrypto.STREAM_CHUNK);
            } catch (IOException unavailable) {
                // The owner may have turned off downloads, or the file is gone. The thumbnail is always allowed.
                if (Thread.currentThread().isInterrupted()) throw unavailable;
            }
        }
        // Thumbnails are a single encrypted chunk.
        return decrypt(download("preview", id, photo.url, 4 * 1024 * 1024), parts[2], key, EnteCrypto.STREAM_CHUNK);
    }

    private byte[] download(String kind, String id, String token, int maxBytes) throws IOException {
        Http.Response response = http.request(FILES + "/" + kind + "/?fileID=" + id, null, null, headers(token), maxBytes);
        if (response.status != 200) throw new IOException("Ente photo download returned HTTP " + response.status);
        return response.body;
    }

    private static byte[] decrypt(byte[] encrypted, String header, byte[] key, int chunk) throws IOException {
        try {
            return EnteCrypto.streamDecrypt(encrypted, EnteCrypto.base64(header), key, chunk);
        } catch (IllegalArgumentException bad) {
            throw new IOException("Unreadable Ente photo", bad);
        }
    }

    private static Map<?, ?> decryptJson(Map<?, ?> blob, String dataField, String headerField, byte[] key) throws IOException {
        byte[] text = decrypt(EnteCrypto.base64(OneDrive.string(blob.get(dataField))), OneDrive.string(blob.get(headerField)), key, EnteCrypto.STREAM_CHUNK);
        try {
            return OneDrive.map(Json.parse(new String(text, java.nio.charset.StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException bad) {
            throw new IOException("Unreadable Ente metadata", bad);
        }
    }

    private Map<String, String> headers(String token) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(TOKEN_HEADER, token);
        String device = deviceTokens.get(token);
        if (device != null) headers.put(DEVICE_HEADER, device);
        return headers;
    }

    private void remember(String token, Http.Response response) {
        String device = response.header("x-link-device-token");
        if (device != null && !device.isEmpty()) deviceTokens.put(token, device);
    }

    /** Turns Ente's refusals into something a person can act on. */
    private static void check(Http.Response response, String what) throws IOException {
        switch (response.status) {
            case 200: return;
            case 401: throw new IOException("Ente " + what + " not found, or it needs a password, which is not supported. "
                + "Check the link, and that the link has no password. Self-hosted Ente servers are not supported");
            case 403: throw new IOException("This Ente link has reached its limit of devices. Raise the device limit in the album's link settings in Ente");
            case 404:
            case 410: throw new IOException("This Ente link is turned off or has expired. Check the album's link settings in Ente");
            default: throw new IOException("Ente returned HTTP " + response.status);
        }
    }

    private static Map<?, ?> json(Http.Response response) throws IOException {
        try {
            return OneDrive.map(Json.parse(response.text()));
        } catch (IllegalArgumentException bad) {
            throw new IOException("Unexpected Ente response", bad);
        }
    }

    private static long number(Object value) { return value instanceof Number ? ((Number) value).longValue() : 0; }

    private static String extension(String title) {
        int dot = title.lastIndexOf('.');
        return dot < 0 ? "" : title.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean isOriginalType(String extension) {
        for (String type : ORIGINAL_TYPES) if (type.equals(extension)) return true;
        return false;
    }

    private static String parameter(URI uri, String name) {
        String query = uri.getRawQuery();
        if (query == null) return "";
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (UnsupportedEncodingException | IllegalArgumentException bad) {
                    return "";
                }
            }
        }
        return "";
    }
}

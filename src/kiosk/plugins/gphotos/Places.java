// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Turns GPS coordinates into "Town, Country" with OpenStreetMap's Nominatim reverse geocoder. Follows its usage
 * policy: an identifying User-Agent, at most one request a second, and results cached so a photo is looked up once.
 * Coordinates are cached to about 1 km, so photos taken around the same spot share one lookup.
 */
final class Places {
    static final String API = "https://nominatim.openstreetmap.org/reverse";
    /**
     * "Undetermined" in BCP 47. No place has names tagged in it, so Nominatim falls back to each place's own name,
     * the one used locally, as it does for requests without a language.
     */
    static final String LOCAL = "und";
    private static final String USER_AGENT = "KioskSatellite-SharedAlbumScreensaver-Location/1.0";
    private static final long MIN_GAP_MS = 1100;
    private static final int MAX_CACHE = 5000;
    private static final int MAX_BYTES = 256 * 1024;
    /**
     * Address fields that name a town, in order of preference. A municipality comes last among the places, since its
     * name often reads "... Municipality" and rarely has a translation.
     */
    private static final String[] TOWN_FIELDS = {"city", "town", "village", "hamlet", "municipality", "suburb", "county", "state"};

    private final Http http;
    private final Map<String, String> cache = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) { return size() > MAX_CACHE; }
    };
    private long lastRequest;

    Places(Http http) { this.http = http; }

    static boolean valid(double latitude, double longitude) {
        return !Double.isNaN(latitude) && !Double.isNaN(longitude) && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180
            && !(latitude == 0 && longitude == 0);
    }

    /**
     * "Town, Country" in the given language, "" when the spot has no town (such as the open sea), or null when the
     * lookup failed and is worth trying again later. Blocks up to a few seconds.
     */
    synchronized String name(double latitude, double longitude, String language) {
        if (!valid(latitude, longitude)) return "";
        String key = String.format(Locale.ROOT, "%.2f,%.2f|%s", latitude, longitude, language);
        String cached = cache.get(key);
        if (cached != null) return cached;
        try {
            long wait = lastRequest + MIN_GAP_MS - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastRequest = System.currentTimeMillis();
            // Neighbourhood detail, so the address names the town itself. At city detail, places such as Danish towns
            // are only named by their municipality.
            String url = String.format(Locale.ROOT, "%s?format=jsonv2&zoom=14&addressdetails=1&lat=%.5f&lon=%.5f", API, latitude, longitude);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("User-Agent", USER_AGENT);
            headers.put("Accept-Language", acceptLanguage(language));
            Http.Response response = http.request(url, null, null, headers, MAX_BYTES);
            // Rate limits and server errors are not cached, so the photo is tried again next time it shows.
            if (response.status != 200) return null;
            String name = parse(response.text());
            cache.put(key, name);
            return name;
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | RuntimeException failed) {
            return null;
        }
    }

    /** Names in the chosen language, falling back to English; LOCAL asks for the names used on the spot. */
    static String acceptLanguage(String language) {
        if (LOCAL.equals(language)) return LOCAL;
        return language.isEmpty() ? "en" : language + ",en;q=0.5";
    }

    /** "Town, Country" from a Nominatim reply. An empty string for the sea or anywhere without an address. */
    static String parse(String json) {
        Map<?, ?> reply = OneDrive.map(Json.parse(json));
        Map<?, ?> address = OneDrive.map(reply.get("address"));
        String town = "";
        for (String field : TOWN_FIELDS) {
            town = OneDrive.string(address.get(field)).trim();
            if (!town.isEmpty()) break;
        }
        String country = OneDrive.string(address.get("country")).trim();
        if (town.isEmpty()) return country;
        return country.isEmpty() ? town : town + ", " + country;
    }
}

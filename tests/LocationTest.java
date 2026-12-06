// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Location captions: OneDrive GPS parsing, the Nominatim lookup and the caption text. */
public final class LocationTest {
    private static int failures;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** Answers every request with the same status and body, and records the URLs and headers. */
    static final class FakeHttp implements Http {
        final List<String> urls = new CopyOnWriteArrayList<>();
        final List<Map<String, String>> headers = new CopyOnWriteArrayList<>();
        int status = 200;
        String body = "";
        boolean fail;

        @Override public Response request(String url, String body, String type, Map<String, String> headers, int max) throws IOException {
            urls.add(url);
            this.headers.add(new HashMap<>(headers));
            if (fail) throw new IOException("offline");
            return new Response(status, url, this.body.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static void main(String[] args) {
        // Nominatim replies.
        check("Eindhoven, Nederland".equals(Places.parse(
            "{\"address\":{\"city\":\"Eindhoven\",\"state\":\"Noord-Brabant\",\"country\":\"Nederland\"}}")), "City and country");
        check("Giethoorn, Nederland".equals(Places.parse(
            "{\"address\":{\"village\":\"Giethoorn\",\"county\":\"Steenwijkerland\",\"country\":\"Nederland\"}}")), "Village wins over county");
        check("".equals(Places.parse("{\"error\":\"Unable to geocode\"}")), "Open sea has no name");
        check("Helsing\u00f8r, Denemarken".equals(Places.parse("{\"address\":{\"town\":\"Helsing\u00f8r\","
            + "\"municipality\":\"Helsing\u00f8r Municipality\",\"country\":\"Denemarken\"}}")), "Town wins over municipality");
        check("Hornb\u00e6k, Denemarken".equals(Places.parse("{\"address\":{\"hamlet\":\"Hornb\u00e6k\","
            + "\"municipality\":\"Helsing\u00f8r Municipality\",\"country\":\"Denemarken\"}}")), "Hamlet wins over municipality");
        check(!Places.valid(Double.NaN, 5) && !Places.valid(0, 0) && !Places.valid(91, 0) && Places.valid(51.44, 5.47), "Coordinate checks");

        // Lookups, caching and rate limit.
        FakeHttp http = new FakeHttp();
        http.body = "{\"address\":{\"town\":\"Veldhoven\",\"country\":\"Nederland\"}}";
        Places places = new Places(http);
        check("Veldhoven, Nederland".equals(places.name(51.4183, 5.4034, "nl")), "Lookup");
        check(http.urls.get(0).startsWith("https://nominatim.openstreetmap.org/reverse?") && http.urls.get(0).contains("zoom=14") && http.urls.get(0).contains("lat=51.41830")
            && http.urls.get(0).contains("lon=5.40340"), "Request URL: " + http.urls.get(0));
        check(http.headers.get(0).get("User-Agent").startsWith("KioskSatellite"), "Identifying User-Agent");
        check(http.headers.get(0).get("Accept-Language").startsWith("nl"), "Language from the tablet");
        places.name(51.4171, 5.4012, "nl");
        check(http.urls.size() == 1, "A photo a few hundred metres away uses the cache");
        long before = System.currentTimeMillis();
        places.name(52.37, 4.89, "nl");
        long waited = System.currentTimeMillis() - before;
        check(http.urls.size() == 2 && waited >= 1000, "Second lookup waits about a second (" + waited + " ms)");

        FakeHttp down = new FakeHttp();
        down.fail = true;
        Places offline = new Places(down);
        check(offline.name(48.85, 2.35, "en") == null, "Offline lookup returns null so it is retried");
        down.fail = false;
        down.status = 429;
        check(offline.name(48.85, 2.35, "en") == null, "Rate-limited lookup is not cached");
        down.status = 200;
        down.body = "{\"address\":{\"city\":\"Paris\",\"country\":\"France\"}}";
        check("Paris, France".equals(offline.name(48.85, 2.35, "en")), "Retry succeeds later");

        // OneDrive's location facet.
        Map<String, Object> item = new HashMap<>();
        Map<String, Object> file = new HashMap<>();
        file.put("mimeType", "image/jpeg");
        item.put("file", file);
        item.put("id", "ABC!s123");
        Map<String, Object> location = new HashMap<>();
        location.put("latitude", 51.4416);
        location.put("longitude", 5.4697);
        item.put("location", location);
        Album.Photo photo = OneDrive.photo(item, "DRIVE1");
        check(photo != null && photo.latitude == 51.4416 && photo.longitude == 5.4697, "OneDrive GPS is read");
        item.remove("location");
        Album.Photo bare = OneDrive.photo(item, "DRIVE1");
        check(bare != null && Double.isNaN(bare.latitude), "No GPS gives NaN");

        // Captions.
        Map<String, Object> settings = new HashMap<>();
        GooglePhotosPlugin.Config on = new GooglePhotosPlugin.Config(settings);
        photo.place = "Eindhoven, Nederland";
        check("Eindhoven, Nederland".equals(GooglePhotosPlugin.caption(photo, on)), "Location caption on by default");
        settings.put("dateCaption", "Month and year");
        Album.Photo dated = new Album.Photo(Album.Source.ONEDRIVE, "x", "u", "", 4, 3, 981158400000L, 51.44, 5.47);
        dated.place = "Eindhoven, Nederland";
        String both = GooglePhotosPlugin.caption(dated, new GooglePhotosPlugin.Config(settings));
        check(both.startsWith("Eindhoven, Nederland \u00b7 ") && both.contains("2001"), "Place and date: " + both);
        settings.put("showLocation", false);
        check(!GooglePhotosPlugin.caption(dated, new GooglePhotosPlugin.Config(settings)).contains("Eindhoven"), "Location can be turned off");
        check(!on.equals(new GooglePhotosPlugin.Config(settings)), "Changing the setting redraws");

        // Caption position.
        Map<String, Object> pos = new HashMap<>();
        Slides.Style corner = new GooglePhotosPlugin.Config(pos).style();
        check(corner.captionX == 2 && !corner.captionTop, "Bottom right by default");
        check("right:3vmin;bottom:3vmin".equals(Slides.captionPlace(corner)), "Default CSS unchanged");
        pos.put("captionPosition", "Top left");
        Slides.Style topLeft = new GooglePhotosPlugin.Config(pos).style();
        check(topLeft.captionX == 0 && topLeft.captionTop && "left:3vmin;top:3vmin".equals(Slides.captionPlace(topLeft)), "Top left");
        pos.put("captionPosition", "Bottom center");
        Slides.Style center = new GooglePhotosPlugin.Config(pos).style();
        check(center.captionX == 1 && !center.captionTop && Slides.captionPlace(center).contains("text-align:center"), "Bottom center");
        check(!new GooglePhotosPlugin.Config(pos).equals(new GooglePhotosPlugin.Config(new HashMap<>())), "Moving the caption redraws");

        // Caption font, with Kiosk Satellite's font choices.
        Slides.Font plain = new GooglePhotosPlugin.Config(new HashMap<>()).style().font;
        check("Rubik".equals(plain.family) && plain.weight == 400 && plain.scale == 1 && plain.shadow && "#FFFFFF".equals(plain.color),
            "Default font is Rubik, regular, white, with a shadow");
        Map<String, Object> look = new HashMap<>();
        look.put("captionFontFamily", "Roboto Slab");
        look.put("captionFontWeight", "Bold");
        look.put("captionSize", 150);
        look.put("captionColor", "#FFCC00");
        look.put("captionShadow", false);
        Slides.Font slab = new GooglePhotosPlugin.Config(look).style().font;
        check("Roboto Slab".equals(slab.family) && slab.weight == 700 && slab.scale == 1.5 && !slab.shadow && slab.argb() == 0xFFFFCC00,
            "Font settings are read");
        check("fonts/robotoslab.ttf".equals(Slides.Font.asset("Roboto Slab")) && Slides.Font.asset("Rubik").isEmpty()
            && Slides.Font.asset("Serif").isEmpty(), "Bundled font files");
        check("serif".equals(new Slides.Font("Serif", 400, 1, "#FFFFFF", true, "").systemFamily()), "System families");
        String css = slab.css();
        check(css.contains("font:700 3.90vmin 'Roboto Slab',serif") && css.contains("color:#FFCC00") && css.contains("text-shadow:none"),
            "Caption CSS: " + css);
        check(new Slides.Font("Comic Sans", 400, 9, "red", true, "").family.equals("Rubik"), "Unknown family and color fall back");
        check(!new GooglePhotosPlugin.Config(look).equals(new GooglePhotosPlugin.Config(new HashMap<>())), "Changing the font redraws");
        look.put("captionFontFamily", "LCD");
        check(new GooglePhotosPlugin.Config(look).style().font.css().contains("font:400 "), "LCD keeps its single weight");
        String page = Slides.slide(null, 0, new Slides.Shot(new Slides.Image(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}, dated, 0, 0), Slides.Fit.FILL, "x"),
            new GooglePhotosPlugin.Config(look).style());
        check(page.contains(".caption{position:absolute;right:3vmin;bottom:3vmin;color:#FFCC00"), "HTML renderer uses the font");

        // Debug location.
        Map<String, Object> debug = new HashMap<>();
        GooglePhotosPlugin.Config quiet = new GooglePhotosPlugin.Config(debug);
        Album.Photo noGps = new Album.Photo(Album.Source.ONEDRIVE, "n", "u", "", 4, 3, 0);
        check(GooglePhotosPlugin.caption(noGps, quiet).isEmpty(), "No GPS shows nothing with debug off");
        debug.put("debugLocation", true);
        GooglePhotosPlugin.Config loud = new GooglePhotosPlugin.Config(debug);
        check(GooglePhotosPlugin.NO_LOCATION.equals(GooglePhotosPlugin.caption(noGps, loud)), "No GPS message with debug on");
        Album.Photo pending = new Album.Photo(Album.Source.ONEDRIVE, "p", "u", "", 4, 3, 0, 51.4, 5.4);
        check(GooglePhotosPlugin.LOOKUP_FAILED.equals(GooglePhotosPlugin.caption(pending, loud)), "Failed lookup message");
        pending.place = "";
        check(GooglePhotosPlugin.NO_TOWN.equals(GooglePhotosPlugin.caption(pending, loud)), "No town message");
        pending.place = "Eindhoven, Nederland";
        check("Eindhoven, Nederland".equals(GooglePhotosPlugin.caption(pending, loud)), "A found town shows as usual");
        check(!loud.equals(quiet), "Turning debug on redraws");

        // Location language.
        Map<String, Object> lang = new HashMap<>();
        check(new GooglePhotosPlugin.Config(lang).lookupLanguage().equals(java.util.Locale.getDefault().getLanguage()), "Device language by default");
        lang.put("locationLanguage", "Deutsch");
        GooglePhotosPlugin.Config german = new GooglePhotosPlugin.Config(lang);
        check("de".equals(german.lookupLanguage()), "Deutsch is de");
        check(!german.equals(new GooglePhotosPlugin.Config(new HashMap<>())), "Changing the language redraws");
        lang.put("locationLanguage", "Local language");
        check(Places.LOCAL.equals(new GooglePhotosPlugin.Config(lang).lookupLanguage()), "Local language");
        check("und".equals(Places.acceptLanguage(Places.LOCAL)), "Local asks for no particular language");
        check("de,en;q=0.5".equals(Places.acceptLanguage("de")), "Other languages fall back to English");
        FakeHttp multi = new FakeHttp();
        multi.body = "{\"address\":{\"city\":\"M\u00fcnchen\",\"country\":\"Deutschland\"}}";
        Places bilingual = new Places(multi);
        bilingual.name(48.14, 11.58, "de");
        bilingual.name(48.14, 11.58, "en");
        check(multi.urls.size() == 2, "Each language is looked up and cached separately");

        if (failures > 0) {
            System.out.println(failures + " failed");
            System.exit(1);
        }
        System.out.println("All location tests passed");
    }
}

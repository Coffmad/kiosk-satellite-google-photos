// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import me.jxl.kiosk.plugins.PluginHost;

/** The clock and weather in the corner: their text, Home Assistant's units and states, and the plugin's wiring. */
public final class HudTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");
    static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    /** 2026-12-14 at the given UTC time. */
    static long at(int hour, int minute, int second) {
        return java.time.ZonedDateTime.of(2026, 12, 14, hour, minute, second, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    static Map<String, Object> snapshot(String state, Object... attributes) {
        Map<String, Object> attrs = new HashMap<>();
        for (int i = 0; i < attributes.length; i += 2) attrs.put((String) attributes[i], attributes[i + 1]);
        Map<String, Object> out = new HashMap<>();
        out.put("status", "available");
        out.put("state", state);
        out.put("attributes", attrs);
        return out;
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(UTC);
        time();
        conditions();
        temperature();
        plugin();
        System.out.println("HudTest passed");
    }

    static void time() {
        String[][] cases = {
            // UTC time, expected 12 hour, expected 24 hour (in UTC)
            {"0:5:0", "12:05 AM", "00:05"}, {"9:7:0", "9:07 AM", "09:07"}, {"12:0:0", "12:00 PM", "12:00"},
            {"13:7:0", "1:07 PM", "13:07"}, {"23:59:59", "11:59 PM", "23:59"},
        };
        for (String[] c : cases) {
            String[] t = c[0].split(":");
            long when = at(Integer.parseInt(t[0]), Integer.parseInt(t[1]), Integer.parseInt(t[2]));
            String[] twelve = Hud.time(when, 12, UTC, Locale.US), twentyFour = Hud.time(when, 24, UTC, Locale.US);
            check((twelve[0] + " " + twelve[1]).equals(c[1]), "12 hour at " + c[0] + ": " + twelve[0] + " " + twelve[1]);
            check(twentyFour[0].equals(c[2]) && twentyFour[1].isEmpty(), "24 hour at " + c[0] + ": " + twentyFour[0]);
        }
        // The kiosk's own time zone decides: 18:30 UTC is 1:30 PM in New York in December.
        String[] local = Hud.time(at(18, 30, 0), 12, NEW_YORK, Locale.US);
        check(local[0].equals("1:30") && local[1].equals("PM"), "Time zone applied: " + local[0] + local[1]);
        check(Hud.time(at(18, 30, 0), 24, NEW_YORK, Locale.US)[0].equals("13:30"), "24 hour in a time zone");
        // The date, with the weekday and month spelled short and no zero before the day.
        check(Hud.date(at(12, 0, 0), UTC, Locale.US).equals("Mon, Dec 14"), "Date: " + Hud.date(at(12, 0, 0), UTC, Locale.US));
        check(Hud.date(at(12, 0, 0) + 86_400_000L, UTC, Locale.US).equals("Tue, Dec 15"), "The day after");
        check(Hud.date(at(1, 0, 0) + 8 * 86_400_000L, UTC, Locale.US).equals("Tue, Dec 22"), "A two digit day");
        check(Hud.date(at(2, 0, 0), NEW_YORK, Locale.US).equals("Sun, Dec 13"), "The date follows the time zone");
        check(Hud.date(at(12, 0, 0), UTC, Locale.FRANCE).startsWith("lun"), "The weekday follows the language: " + Hud.date(at(12, 0, 0), UTC, Locale.FRANCE));
        check(Hud.untilNextMinute(at(9, 7, 0), UTC) == 60_000 && Hud.untilNextMinute(at(9, 7, 45), UTC) == 15_000, "Time to the next minute");
        check(Hud.untilNextMinute(at(9, 7, 59) + 999, UTC) == 1, "One millisecond before the minute");
        check(Hud.NONE.isEmpty() && !new Hud(12, "", "", "").isEmpty() && new Hud(0, "", "", "1°").hasWeather(), "What counts as showing something");
    }

    static void conditions() {
        // Every state a Home Assistant weather entity can have.
        String[] known = {"clear-night", "cloudy", "exceptional", "fog", "hail", "lightning", "lightning-rainy", "partlycloudy", "pouring",
            "rainy", "snowy", "snowy-rainy", "sunny", "windy", "windy-variant"};
        for (String state : known) {
            String icon = Weather.icon(state);
            check(icon != null && icon.startsWith("mdi:"), "An icon for " + state);
            Hud hud = Weather.hud(0, snapshot(state, "temperature", 20, "temperature_unit", "°C"), Weather.SAME_UNIT);
            check(hud.icon.equals(icon) && !hud.condition.isEmpty(), "The HUD carries the icon for " + state);
        }
        check(Weather.icon("sunny").equals("mdi:weather-sunny") && Weather.icon("partlycloudy").equals("mdi:weather-partly-cloudy"), "Icon names");
        check(Weather.label("partlycloudy").equals("Partly cloudy") && Weather.label("clear-night").equals("Clear night"), "Labels");
        // A state of some other integration still shows, as words.
        Hud odd = Weather.hud(0, snapshot("tornado_warning"), Weather.SAME_UNIT);
        check(odd.icon.isEmpty() && odd.condition.equals("Tornado warning"), "Unknown condition shows as words: " + odd.condition);
        // Nothing is shown for an entity that has no reading.
        for (String state : new String[] {"unavailable", "unknown", ""}) {
            check(!Weather.hud(0, snapshot(state, "temperature", 20), Weather.SAME_UNIT).hasWeather(), "No weather while " + (state.isEmpty() ? "empty" : state));
        }
        Map<String, Object> missing = snapshot("sunny");
        missing.put("status", "missing");
        check(!Weather.hud(0, missing, Weather.SAME_UNIT).hasWeather(), "No weather while the entity is missing");
        check(!Weather.hud(0, null, Weather.SAME_UNIT).hasWeather(), "No weather before Home Assistant answers");
    }

    static void temperature() {
        Map<String, Object> celsius = snapshot("rainy", "temperature", 21.6, "temperature_unit", "°C");
        Map<String, Object> fahrenheit = snapshot("rainy", "temperature", 71.4, "temperature_unit", "°F");
        check(Weather.hud(0, celsius, Weather.SAME_UNIT).temperature.equals("22°C"), "Celsius as Home Assistant says");
        check(Weather.hud(0, fahrenheit, Weather.SAME_UNIT).temperature.equals("71°F"), "Fahrenheit as Home Assistant says");
        check(Weather.hud(0, celsius, Weather.FAHRENHEIT).temperature.equals("71°F"), "Celsius converted to Fahrenheit");
        check(Weather.hud(0, fahrenheit, Weather.CELSIUS).temperature.equals("22°C"), "Fahrenheit converted to Celsius");
        check(Weather.hud(0, celsius, Weather.CELSIUS).temperature.equals("22°C"), "Same unit is not converted");
        check(Weather.hud(0, snapshot("sunny", "temperature", -4.6, "temperature_unit", "C"), Weather.SAME_UNIT).temperature.equals("-5°C"), "Negative, and a unit without the degree sign");
        check(Weather.hud(0, snapshot("sunny", "temperature", "7.4", "temperature_unit", "℃"), Weather.SAME_UNIT).temperature.equals("7°C"), "A number as text, and the one character unit");
        check(Weather.hud(0, snapshot("sunny", "temperature", 273.15, "temperature_unit", "K"), Weather.CELSIUS).temperature.equals("0°C"), "Kelvin converted");

        // No unit from Home Assistant: the number is labeled with the chosen unit, or has none.
        Map<String, Object> bare = snapshot("sunny", "temperature", 68);
        check(Weather.hud(0, bare, Weather.SAME_UNIT).temperature.equals("68°"), "No unit known and none chosen");
        check(Weather.hud(0, bare, Weather.FAHRENHEIT).temperature.equals("68°F"), "No unit known: label with the chosen one");
        check(Weather.hud(0, bare, Weather.CELSIUS).temperature.equals("68°C"), "A chosen unit is not converted when the source is unknown");

        check(!Weather.hud(0, snapshot("sunny"), Weather.SAME_UNIT).temperature.equals("null"), "No temperature attribute is no temperature");
        check(Weather.hud(0, snapshot("sunny"), Weather.SAME_UNIT).temperature.isEmpty(), "No temperature attribute is empty");
    }

    /** Records what the plugin follows. */
    static class Host extends NativeTest.Host {
        final List<String> followed = new CopyOnWriteArrayList<>();
        /** Only the Home Assistant entities, not the screensaver and screen events the plugin always hears. */
        List<String> entities() {
            List<String> only = new ArrayList<>();
            for (String event : followed) if (event.startsWith("ha.entity.")) only.add(event);
            return only;
        }
        @Override public void subscribe(String event) { followed.add(event); }
        @Override public void unsubscribe(String event) { followed.remove(event); }
    }

    static Map<String, Object> settings(String clock, String weather, String unit) {
        Map<String, Object> settings = NativeTest.settings("");
        settings.put("clock", clock);
        settings.put("weatherEntity", weather);
        settings.put("temperatureUnit", unit);
        return settings;
    }

    static void plugin() throws Exception {
        Host host = new Host();
        GooglePhotosPlugin plugin = new GooglePhotosPlugin(new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
            @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) { throw new AssertionError("No network"); }
        }));
        plugin.start(host, settings("24 hour", "weather.home", Weather.SAME_UNIT));
        try {
            Native.Screen screen = NativeTest.screenOf(host.factory);
            check(host.entities().equals(Collections.singletonList("ha.entity.weather.home")), "Follows the weather entity: " + host.entities());
            check(screen.hud().clock == 24 && !screen.hud().hasWeather(), "The clock shows before Home Assistant has answered");

            // The plugin page says what it is waiting for, so a missing weather can be told from one not set up.
            Thread.sleep(300);
            check(host.status.contains("Weather: waiting for Home Assistant to report weather.home"), "Status while waiting: " + host.status);
            plugin.onEvent("ks.ha.entity.weather.home", snapshot("rainy", "temperature", 21.6, "temperature_unit", "°C"));
            check(host.status.contains("Weather: Rainy, 22°C."), "Status once it arrives: " + host.status);
            check(screen.hud().icon.equals("mdi:weather-rainy") && screen.hud().temperature.equals("22°C"), "Weather arrives: " + screen.hud().temperature);

            // A later view still gets it, like a screensaver that starts after the weather arrived.
            NativeTest.Recorder late = new NativeTest.Recorder() {
                @Override public void hud(Hud hud) { hudSeen.add(hud); }
            };
            screen.attach(late);
            check(!late.hudSeen.isEmpty() && late.hudSeen.get(0).temperature.equals("22°C"), "A view created later is told the weather");
            screen.detach(late);

            // Changing a setting redraws at once, without a new event.
            plugin.configure(settings("12 hour", "weather.home", Weather.FAHRENHEIT));
            check(screen.hud().clock == 12 && screen.hud().temperature.equals("71°F"), "Settings apply to what is already known: " + screen.hud().temperature);
            check(host.entities().equals(Collections.singletonList("ha.entity.weather.home")), "Nothing is subscribed twice");

            // Another weather entity: the old one is dropped, and its reading is forgotten.
            plugin.configure(settings("12 hour", "weather.cabin", Weather.CELSIUS));
            check(host.entities().equals(Collections.singletonList("ha.entity.weather.cabin")), "Switched entity: " + host.entities());
            check(!screen.hud().hasWeather(), "The old weather is not shown for the new entity");
            plugin.onEvent("ks.ha.entity.weather.home", snapshot("sunny", "temperature", 1));
            check(screen.hud().icon.isEmpty(), "An event from an entity no longer followed is ignored");

            // An entity that goes away.
            plugin.onEvent("ks.ha.entity.weather.cabin", snapshot("snowy"));
            check(host.status.contains("Weather: Snowy (no temperature from weather.cabin)."), "Status without a temperature: " + host.status);
            check(screen.hud().icon.equals("mdi:weather-snowy"), "New entity shown");
            Map<String, Object> gone = snapshot("");
            gone.put("status", "missing");
            plugin.onEvent("ks.ha.entity.weather.cabin", gone);
            check(screen.hud().icon.isEmpty(), "Hidden when the entity goes missing");
            check(host.status.contains("weather.cabin was not found in Home Assistant"), "Status for a missing entity: " + host.status);
            Map<String, Object> offline = snapshot("");
            offline.put("status", "disconnected");
            plugin.onEvent("ks.ha.entity.weather.cabin", offline);
            check(host.status.contains("not connected to Home Assistant (disconnected)"), "Status while disconnected: " + host.status);
            plugin.onEvent("ks.ha.entity.weather.cabin", snapshot("unavailable"));
            check(host.status.contains("weather.cabin is unavailable"), "Status for an unavailable entity: " + host.status);

            // Everything off.
            plugin.configure(settings("Off", "", Weather.SAME_UNIT));
            check(host.entities().isEmpty() && screen.hud().isEmpty(), "Everything off follows nothing: " + host.entities());
            check(!host.status.contains("Weather:"), "No weather line when no entity is chosen: " + host.status);
            // Garbage in an entity setting is not followed.
            plugin.configure(settings("Off", "weather.home; drop", Weather.SAME_UNIT));
            check(host.entities().isEmpty(), "Invalid entity IDs are ignored");
        } finally {
            plugin.stop();
        }

        // Kiosk Satellite before the native screensaver cannot show them, and the settings page says so.
        NativeTest.OldHost old = new NativeTest.OldHost();
        GooglePhotosPlugin legacy = new GooglePhotosPlugin(new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
            @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) { throw new AssertionError("No network"); }
        }));
        legacy.start(old, settings("24 hour", "", Weather.SAME_UNIT));
        try {
            Thread.sleep(300);
            check(old.status != null && old.status.contains("2026.10.35"), "Older versions are told why nothing shows: " + old.status);
        } finally {
            legacy.stop();
        }

        // With the settings off, an older version hears nothing about it.
        NativeTest.OldHost quiet = new NativeTest.OldHost();
        GooglePhotosPlugin plain = new GooglePhotosPlugin(new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
            @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) { throw new AssertionError("No network"); }
        }));
        plain.start(quiet, settings("Off", "", Weather.SAME_UNIT));
        try {
            Thread.sleep(300);
            check(quiet.status == null || !quiet.status.contains("2026.10.35"), "No note when nothing is switched on: " + quiet.status);
        } finally {
            plain.stop();
        }
    }
}

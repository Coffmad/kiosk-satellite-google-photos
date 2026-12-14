// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.util.Locale;
import java.util.Map;

/**
 * Turns a Home Assistant weather entity into what the screensaver shows. Its state is the outdoor condition and
 * its attributes carry the outdoor temperature and the unit it is in.
 */
final class Weather {
    static final String SAME_UNIT = "Same as Home Assistant";
    static final String FAHRENHEIT = "Fahrenheit";
    static final String CELSIUS = "Celsius";

    private Weather() {}

    /** The icon for one of Home Assistant's weather conditions, or null for any other. */
    static String icon(String condition) {
        switch (condition) {
            case "clear-night": return "mdi:weather-night";
            case "cloudy": return "mdi:weather-cloudy";
            case "exceptional": return "mdi:alert-circle-outline";
            case "fog": return "mdi:weather-fog";
            case "hail": return "mdi:weather-hail";
            case "lightning": return "mdi:weather-lightning";
            case "lightning-rainy": return "mdi:weather-lightning-rainy";
            case "partlycloudy": return "mdi:weather-partly-cloudy";
            case "pouring": return "mdi:weather-pouring";
            case "rainy": return "mdi:weather-rainy";
            case "snowy": return "mdi:weather-snowy";
            case "snowy-rainy": return "mdi:weather-snowy-rainy";
            case "sunny": return "mdi:weather-sunny";
            case "windy": return "mdi:weather-windy";
            case "windy-variant": return "mdi:weather-windy-variant";
            default: return null;
        }
    }

    /** The condition in words. */
    static String label(String condition) {
        switch (condition) {
            case "clear-night": return "Clear night";
            case "lightning":
            case "lightning-rainy": return "Thunderstorm";
            case "partlycloudy": return "Partly cloudy";
            case "snowy-rainy": return "Sleet";
            case "windy-variant": return "Windy";
            default:
                String words = condition.replace('-', ' ').replace('_', ' ');
                return words.isEmpty() ? words : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
        }
    }

    /**
     * The HUD for a clock format and the latest snapshot of the weather entity, which is null when none is chosen or
     * Home Assistant has not answered yet. A snapshot has status, state and attributes, as Kiosk Satellite delivers it.
     */
    static Hud hud(int clock, Map<?, ?> weather, String unitChoice) {
        String icon = "", condition = "";
        if (usable(weather)) {
            String state = (String) weather.get("state");
            String known = icon(state);
            icon = known == null ? "" : known;
            condition = label(state);
        }
        Double value = null;
        String source = null;
        if (usable(weather)) {
            value = number(attributes(weather).get("temperature"));
            source = unit(attributes(weather).get("temperature_unit"));
        }
        String temperature = "";
        if (value != null) {
            // The chosen unit, or what Home Assistant said. A number with no unit stays as it is.
            String target = FAHRENHEIT.equals(unitChoice) ? "F" : CELSIUS.equals(unitChoice) ? "C" : source;
            if (target != null && source != null && !target.equals(source)) value = convert(value, source, target);
            temperature = Math.round(value) + "°" + (target == null || target.equals("K") ? "" : target);
        }
        return new Hud(clock, icon, condition, temperature);
    }

    static double convert(double value, String from, String to) {
        double celsius = from.equals("F") ? (value - 32) * 5 / 9 : from.equals("K") ? value - 273.15 : value;
        return to.equals("F") ? celsius * 9 / 5 + 32 : to.equals("K") ? celsius + 273.15 : celsius;
    }

    /** "C", "F" or "K" from a unit such as "°C", or null when Home Assistant gave none we know. */
    static String unit(Object text) {
        if (!(text instanceof String)) return null;
        String upper = ((String) text).toUpperCase(Locale.ROOT).replace("°", "").replace("℃", "C").replace("℉", "F").trim();
        return upper.equals("C") || upper.equals("F") || upper.equals("K") ? upper : null;
    }

    /** A snapshot that holds a reading: not missing, unknown or unavailable. */
    private static boolean usable(Map<?, ?> snapshot) {
        if (snapshot == null) return false;
        Object status = snapshot.get("status"), state = snapshot.get("state");
        if (status != null && !"available".equals(status)) return false;
        return state instanceof String && !state.equals("unknown") && !state.equals("unavailable") && !((String) state).isEmpty();
    }

    private static Map<?, ?> attributes(Map<?, ?> snapshot) { return OneDrive.map(snapshot.get("attributes")); }

    private static Double number(Object value) {
        try {
            double parsed = value instanceof Number ? ((Number) value).doubleValue() : value instanceof String ? Double.parseDouble((String) value) : Double.NaN;
            return Double.isNaN(parsed) || Double.isInfinite(parsed) ? null : parsed;
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}

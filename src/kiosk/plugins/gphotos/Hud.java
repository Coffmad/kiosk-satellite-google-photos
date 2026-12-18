// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * What the screensaver shows besides the photo, in the lower left corner: the date, the time below it, and the
 * weather to the right of the time.
 * Immutable, so the worker can hand it to the views on screen. The text is worked out here, apart from Android,
 * and the view only draws it.
 */
final class Hud {
    static final Hud NONE = new Hud(0, "", "", "");

    /** 0 for no clock, 12 or 24 for that hour format. */
    final int clock;
    /** A Material Design Icon name such as "mdi:weather-rainy", or empty. */
    final String icon;
    /** The condition in words, drawn in place of the icon when KS has no icon of that name. */
    final String condition;
    /** The temperature such as "72°F", or empty. */
    final String temperature;

    Hud(int clock, String icon, String condition, String temperature) {
        this.clock = clock;
        this.icon = icon;
        this.condition = condition;
        this.temperature = temperature;
    }

    boolean hasWeather() { return !icon.isEmpty() || !condition.isEmpty() || !temperature.isEmpty(); }

    boolean isEmpty() { return clock == 0 && !hasWeather(); }

    /**
     * The time as {digits, marker}: {"3:07", "PM"} on a 12 hour clock, {"15:07", ""} on a 24 hour clock. Hours on
     * the 12 hour clock have no leading zero, hours on the 24 hour clock do.
     */
    static String[] time(long millis, int clock, TimeZone zone, Locale locale) {
        Calendar calendar = Calendar.getInstance(zone, Locale.ROOT);
        calendar.setTimeInMillis(millis);
        int hour = calendar.get(Calendar.HOUR_OF_DAY), minute = calendar.get(Calendar.MINUTE);
        String minutes = (minute < 10 ? "0" : "") + minute;
        if (clock == 24) return new String[] {(hour < 10 ? "0" : "") + hour + ":" + minutes, ""};
        int twelve = hour % 12 == 0 ? 12 : hour % 12;
        SimpleDateFormat marker = new SimpleDateFormat("a", locale);
        marker.setTimeZone(zone);
        return new String[] {twelve + ":" + minutes, marker.format(new java.util.Date(millis))};
    }

    /** The date as "Tue, Dec 15", with the day and month names in the device's language. */
    static String date(long millis, TimeZone zone, Locale locale) {
        SimpleDateFormat format = new SimpleDateFormat("EEE, MMM d", locale);
        format.setTimeZone(zone);
        return format.format(new java.util.Date(millis));
    }

    /** Milliseconds until the clock next changes, at the start of the next minute. */
    static long untilNextMinute(long millis, TimeZone zone) {
        long local = millis + zone.getOffset(millis);
        return 60_000 - Math.floorMod(local, 60_000L);
    }
}

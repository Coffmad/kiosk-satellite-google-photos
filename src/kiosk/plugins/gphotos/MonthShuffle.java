// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Random;

/**
 * A weighted shuffle that favors photos taken in the current month of any year. Photos are still each shown once
 * per round, but the order is drawn so that, at every step, a photo taken in this month is {@code weight} times as
 * likely to come next as any other photo. Photos with no date taken count as other months.
 *
 * <p>Uses the Efraimidis-Spirakis method: each photo gets the key {@code ln(u) / weight} for a uniform random
 * {@code u}, and sorting by key gives weighted sampling without replacement in one pass.
 */
final class MonthShuffle {
    private MonthShuffle() {}

    /** The calendar month a photo was taken in, 0 to 11, in the device's time zone, or -1 when unknown. */
    static int month(Album.Photo photo) {
        if (photo.taken <= 0) return -1;
        return month(photo.taken);
    }

    /** The calendar month of an epoch time, 0 to 11, in the device's time zone. */
    static int month(long epochMillis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(epochMillis);
        return calendar.get(Calendar.MONTH);
    }

    /**
     * Reorders {@code bag}, a list of indexes into {@code photos}, in place. The bag is consumed from its end, so
     * the photo drawn first ends up last.
     */
    static void shuffle(List<Integer> bag, List<Album.Photo> photos, int month, double weight, Random random) {
        int n = bag.size();
        double[] keys = new double[n];
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            Album.Photo photo = photos.get(bag.get(i));
            double w = month(photo) == month ? weight : 1;
            // 1 - nextDouble() is in (0, 1], so the log is finite.
            keys[i] = Math.log(1 - random.nextDouble()) / w;
            order[i] = i;
        }
        // Ascending: the highest key, the first draw, lands at the end of the bag.
        java.util.Arrays.sort(order, (a, b) -> Double.compare(keys[a], keys[b]));
        List<Integer> sorted = new ArrayList<>(n);
        for (int i : order) sorted.add(bag.get(i));
        for (int i = 0; i < n; i++) bag.set(i, sorted.get(i));
    }
}

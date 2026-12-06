// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.util.List;

/**
 * Chooses a second vertical photo to show beside a first on a landscape screen, the way Google's own displays do:
 * preferably one taken around the same time, so the two halves belong together.
 */
final class Pairs {
    private Pairs() {}

    /** A partner taken within this long of the first photo counts as the same occasion. */
    static final long CLOSE_MS = 31L * 24 * 60 * 60 * 1000;

    /** Whether a photo is clearly taller than it is wide. Square photos and unknown sizes are not. */
    static boolean portrait(Album.Photo photo) {
        return photo.width > 0 && photo.height > 0 && (double) photo.width / photo.height < 1 - GooglePhotosPlugin.SQUARE;
    }

    /**
     * The position in {@code bag} of the partner for {@code first}, or -1 when no vertical photo is left. The bag is
     * consumed from its end, so the search runs from there. With byDate, the vertical photo taken closest to the first
     * wins when it is within {@link #CLOSE_MS}. Otherwise, when dates are unknown, or without byDate, the next vertical
     * photo in the bag does: a random partner that keeps the shuffle's order and weighting.
     */
    static int partner(List<Integer> bag, List<Album.Photo> photos, Album.Photo first, boolean byDate) {
        int next = -1, nearest = -1;
        long best = Long.MAX_VALUE;
        for (int i = bag.size() - 1; i >= 0; i--) {
            Album.Photo candidate = photos.get(bag.get(i));
            if (!portrait(candidate) || candidate.id.equals(first.id)) continue;
            if (next < 0) next = i;
            if (!byDate) break;
            if (first.taken > 0 && candidate.taken > 0) {
                long gap = Math.abs(candidate.taken - first.taken);
                if (gap < best) {
                    best = gap;
                    nearest = i;
                }
            }
        }
        return nearest >= 0 && best <= CLOSE_MS ? nearest : next;
    }
}

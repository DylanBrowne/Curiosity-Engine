package com.curiosityengine.api.error;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * No place to suggest lies in the range. The message is shown to the reader. It says how far the closest place is, so
 * that the range can be widened to reach it.
 */
public class NoPlaceInRangeException extends RuntimeException {

    public NoPlaceInRangeException(Double minKm, Double maxKm, double closestKm) {
        super(message(minKm, maxKm, closestKm));
    }

    private static String message(Double minKm, Double maxKm, double closestKm) {
        // Rounded away from the range: a range widened to the number in the text then holds the place.
        boolean beyond = maxKm != null && closestKm > maxKm;
        String closest = number(BigDecimal.valueOf(closestKm)
                .setScale(1, beyond ? RoundingMode.CEILING : RoundingMode.FLOOR)
                .doubleValue());
        if (minKm == null) {
            return "No place within " + number(maxKm) + " km of this position. The closest one is " + closest
                    + " km away.";
        }
        if (maxKm == null) {
            return "No place at least " + number(minKm) + " km from this position. The farthest one is " + closest
                    + " km away.";
        }
        return "No place between " + number(minKm) + " and " + number(maxKm)
                + " km from this position. The one closest to that range is " + closest + " km away.";
    }

    /** A whole number without ".0". */
    private static String number(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}

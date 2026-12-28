package com.curiosityengine.api.suggestion;

import static com.curiosityengine.api.suggestion.Numbers.requireFinite;
import static com.curiosityengine.api.suggestion.Numbers.requireWithin;

import com.curiosityengine.api.error.InvalidRangeException;

/**
 * Where a suggestion may lie: a position and a distance range from it, each of which may be left out. It checks itself,
 * so a range that makes no sense never reaches the database. A message names the parameter and never its value, which
 * may be the position of whoever asks.
 */
record Range(Double lat, Double lon, Double minKm, Double maxKm) {

    Range {
        // First, because every comparison with NaN is false and would let it pass the checks below.
        requireFinite("lat", lat);
        requireFinite("lon", lon);
        requireFinite("minKm", minKm);
        requireFinite("maxKm", maxKm);
        if ((lat == null) != (lon == null)) {
            throw new InvalidRangeException("The parameters 'lat' and 'lon' belong together. Give both or neither.");
        }
        requireWithin("lat", lat, 90);
        requireWithin("lon", lon, 180);
        requireNotNegative("minKm", minKm);
        requireNotNegative("maxKm", maxKm);
        if (lat == null && (minKm != null || maxKm != null)) {
            throw new InvalidRangeException("A distance range needs a position. Give 'lat' and 'lon' with it.");
        }
        if (minKm != null && maxKm != null && minKm > maxKm) {
            throw new InvalidRangeException("The parameter 'minKm' must not be greater than 'maxKm'.");
        }
    }

    /** Without the position, so that a range in a log line or an error cannot give it away. */
    @Override
    public String toString() {
        return "Range[position=" + (hasPosition() ? "given" : "none") + ", minKm=" + minKm + ", maxKm=" + maxKm + "]";
    }

    boolean hasPosition() {
        return lat != null;
    }

    boolean hasEnds() {
        return minKm != null || maxKm != null;
    }

    private static void requireNotNegative(String name, Double value) {
        if (value != null && value < 0) {
            throw new InvalidRangeException("The parameter '" + name + "' must not be negative.");
        }
    }
}

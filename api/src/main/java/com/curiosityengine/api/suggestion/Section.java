package com.curiosityengine.api.suggestion;

import static com.curiosityengine.api.suggestion.Numbers.requireFinite;
import static com.curiosityengine.api.suggestion.Numbers.requireWithin;

import com.curiosityengine.api.error.InvalidRangeException;
import org.jspecify.annotations.Nullable;

/**
 * The part of the map where suggestions may lie: its four sides in degrees, which may all be left out. It checks itself,
 * so a section that makes no sense never reaches the database. A message names the parameter and never its value,
 * because whoever asks may be in the middle of the section. A section across the 180th meridian is not supported.
 */
record Section(@Nullable Double west, @Nullable Double south, @Nullable Double east, @Nullable Double north) {

    Section {
        requireFinite("west", west);
        requireFinite("south", south);
        requireFinite("east", east);
        requireFinite("north", north);
        if ((west == null) != (south == null) || (west == null) != (east == null) || (west == null) != (north == null)) {
            throw new InvalidRangeException(
                    "The parameters 'west', 'south', 'east' and 'north' belong together. Give all or none.");
        }
        requireWithin("west", west, 180);
        requireWithin("south", south, 90);
        requireWithin("east", east, 180);
        requireWithin("north", north, 90);
        if (west != null && west >= east) {
            throw new InvalidRangeException("The parameter 'west' must be less than 'east'.");
        }
        if (south != null && south >= north) {
            throw new InvalidRangeException("The parameter 'south' must be less than 'north'.");
        }
    }

    /** Without the sides, so that a section in a log line or an error cannot give a position away. */
    @Override
    public String toString() {
        return "Section[sides=" + (hasSides() ? "given" : "none") + "]";
    }

    boolean hasSides() {
        return west != null;
    }
}

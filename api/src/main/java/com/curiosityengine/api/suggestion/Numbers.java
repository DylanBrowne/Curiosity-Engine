package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.error.InvalidRangeException;

/**
 * Checks of a number that a request gave, or did not give. A message names the parameter and never its value, which may
 * be a position.
 */
final class Numbers {

    private Numbers() {
    }

    /** Before any comparison, because every comparison with NaN is false and would let it pass. */
    static void requireFinite(String name, Double value) {
        if (value != null && !Double.isFinite(value)) {
            throw new InvalidRangeException("The parameter '" + name + "' must be a finite number.");
        }
    }

    static void requireWithin(String name, Double value, int limit) {
        if (value != null && Math.abs(value) > limit) {
            throw new InvalidRangeException(
                    "The parameter '" + name + "' must be between -" + limit + " and " + limit + ".");
        }
    }
}

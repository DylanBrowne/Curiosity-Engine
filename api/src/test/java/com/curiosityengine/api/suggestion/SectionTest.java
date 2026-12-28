package com.curiosityengine.api.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.api.error.InvalidRangeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SectionTest {

    @Test
    void sidesMustBeFinite() {
        assertRefused(Double.NaN, 47.5, -122.2, 47.7, "The parameter 'west' must be a finite number.");
    }

    /** Each side is left out alone, and each limit is exceeded alone, so that none of these checks can go missing. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                   | 47.5  | -122.2 | 47.7  | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            -122.4 |       | -122.2 | 47.7  | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            -122.4 | 47.5  |        | 47.7  | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            -122.4 | 47.5  | -122.2 |       | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            -122.4 | 47.5  |        |       | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            -180.1 | 47.5  | -122.2 | 47.7  | The parameter 'west' must be between -180 and 180.
            180.1  | 47.5  | -122.2 | 47.7  | The parameter 'west' must be between -180 and 180.
            -122.4 | -90.1 | -122.2 | 47.7  | The parameter 'south' must be between -90 and 90.
            -122.4 | 90.1  | -122.2 | 47.7  | The parameter 'south' must be between -90 and 90.
            -122.4 | 47.5  | -180.1 | 47.7  | The parameter 'east' must be between -180 and 180.
            -122.4 | 47.5  | 180.1  | 47.7  | The parameter 'east' must be between -180 and 180.
            -122.4 | 47.5  | -122.2 | -90.1 | The parameter 'north' must be between -90 and 90.
            -122.4 | 47.5  | -122.2 | 90.1  | The parameter 'north' must be between -90 and 90.
            """)
    void sidesBelongTogetherAndHaveLimits(Double west, Double south, Double east, Double north, String message) {
        assertRefused(west, south, east, north, message);
    }

    @Test
    void westIsWestOfEast() {
        assertRefused(-122.2, 47.5, -122.4, 47.7, "The parameter 'west' must be less than 'east'.");
    }

    @Test
    void southIsSouthOfNorth() {
        assertRefused(-122.4, 47.7, -122.2, 47.7, "The parameter 'south' must be less than 'north'.");
    }

    @Test
    void noSidesAreValid() {
        assertThat(new Section(null, null, null, null).hasSides()).isFalse();
    }

    /** A section may end up in a log line or in an exception's text, and the position must not go with it. */
    @Test
    void textOfASectionLeavesTheSidesOut() {
        assertThat(new Section(-122.4, 47.5, -122.2, 47.7)).hasToString("Section[sides=given]");
    }

    /** The message names the parameter and never its value, which may be a position. */
    private static void assertRefused(Double west, Double south, Double east, Double north, String message) {
        assertThatThrownBy(() -> new Section(west, south, east, north))
                .isInstanceOf(InvalidRangeException.class)
                .hasMessage(message);
    }
}

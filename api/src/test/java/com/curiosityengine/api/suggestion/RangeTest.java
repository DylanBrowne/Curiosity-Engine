package com.curiosityengine.api.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.api.error.InvalidRangeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RangeTest {

    /** An empty column is a parameter that was not given. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", textBlock = """
            -,     -,      -,   -
            47.6,  -122.3, -,   -
            90,    180,    -,   -
            -90,   -180,   -,   -
            47.6,  -122.3, 0,   -
            47.6,  -122.3, -,   0
            47.6,  -122.3, 5,   5
            47.6,  -122.3, 1,   2
            """)
    void acceptsWhatMakesSense(Double lat, Double lon, Double minKm, Double maxKm) {
        assertThatCode(() -> new Range(lat, lon, minKm, maxKm)).doesNotThrowAnyException();
    }

    /** The message names the parameter and never the value, which may be a position. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            NaN    | -122.3    | -        | -        | The parameter 'lat' must be a finite number.
            47.6   | Infinity  | -        | -        | The parameter 'lon' must be a finite number.
            47.6   | -122.3    | -Infinity | -       | The parameter 'minKm' must be a finite number.
            47.6   | -122.3    | -        | NaN      | The parameter 'maxKm' must be a finite number.
            47.6   | -         | -        | -        | The parameters 'lat' and 'lon' belong together. Give both or neither.
            -      | -122.3    | -        | -        | The parameters 'lat' and 'lon' belong together. Give both or neither.
            90.1   | -122.3    | -        | -        | The parameter 'lat' must be between -90 and 90.
            -90.1  | -122.3    | -        | -        | The parameter 'lat' must be between -90 and 90.
            47.6   | 180.1     | -        | -        | The parameter 'lon' must be between -180 and 180.
            47.6   | -180.1    | -        | -        | The parameter 'lon' must be between -180 and 180.
            47.6   | -122.3    | -1       | -        | The parameter 'minKm' must not be negative.
            47.6   | -122.3    | -        | -1       | The parameter 'maxKm' must not be negative.
            -      | -         | 1        | -        | A distance range needs a position. Give 'lat' and 'lon' with it.
            -      | -         | -        | 1        | A distance range needs a position. Give 'lat' and 'lon' with it.
            47.6   | -122.3    | 2        | 1        | The parameter 'minKm' must not be greater than 'maxKm'.
            """)
    void refusesTheRest(Double lat, Double lon, Double minKm, Double maxKm, String message) {
        assertThatThrownBy(() -> new Range(lat, lon, minKm, maxKm))
                .isInstanceOf(InvalidRangeException.class)
                .hasMessage(message);
    }

    /** A range may end up in a log line or in an exception's text, and the position must not go with it. */
    @Test
    void textOfARangeLeavesThePositionOut() {
        assertThat(new Range(47.61234, -122.33987, 1.0, 2.5))
                .hasToString("Range[position=given, minKm=1.0, maxKm=2.5]");
        assertThat(new Range(null, null, null, null)).hasToString("Range[position=none, minKm=null, maxKm=null]");
    }
}

package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MomentDateTest {

    @Test
    void oneDayShowsTheDay() {
        MomentDate expected = new MomentDate(1963, 1963, LocalDate.of(1963, 6, 20));

        assertThat(MomentDate.of("1963-06-20", "1963-06-20")).contains(expected);
        assertThat(MomentDate.of("1963-06-20", null)).contains(expected);
        assertThat(expected.phrase()).isEqualTo("on 20 June 1963");
        assertThat(expected.label()).isEqualTo("20 June 1963");
    }

    @Test
    void rangeWithinAYearShowsTheYear() {
        assertThat(MomentDate.of("1962-02-07", "1962-10-31")).hasValueSatisfying(date -> {
            assertThat(date).isEqualTo(new MomentDate(1962, 1962, null));
            assertThat(date.phrase()).isEqualTo("in 1962");
            assertThat(date.label()).isEqualTo("1962");
        });
    }

    @Test
    void rangeAcrossYearsShowsBothYears() {
        assertThat(MomentDate.of("1966", "1967")).hasValueSatisfying(date -> {
            assertThat(date).isEqualTo(new MomentDate(1966, 1967, null));
            assertThat(date.phrase()).isEqualTo("between 1966 and 1967");
            assertThat(date.label()).isEqualTo("1966 to 1967");
        });
        assertThat(MomentDate.of("1966-12-31", "1967-01-01")).contains(new MomentDate(1966, 1967, null));
    }

    @Test
    void monthOrLoneEndShowsTheYear() {
        MomentDate expected = new MomentDate(1965, 1965, null);

        assertThat(MomentDate.of("1965-08", null)).contains(expected);
        assertThat(MomentDate.of(null, "1965-08")).contains(expected);
        assertThat(MomentDate.of("1965-08", "1965-08")).contains(expected);
        assertThat(expected.phrase()).isEqualTo("in 1965");
    }

    @Test
    void noDatesIsNoDate() {
        assertThat(MomentDate.of(null, null)).isEmpty();
        assertThat(MomentDate.of("", "")).isEmpty();
    }

    /** The day is only the last one it can have been, or the end is too vague to be the same day. */
    @Test
    void dayThatIsNotTheWholeRecordIsNotShown() {
        assertThat(MomentDate.of(null, "1965-08-20")).contains(new MomentDate(1965, 1965, null));
        assertThat(MomentDate.of("1965-08-20", "1965-08")).contains(new MomentDate(1965, 1965, null));
    }

    @ParameterizedTest
    @CsvSource({"1967,1966", "1965-08-20,1965-08-19", "1965-08-20,1965-07", "1965-08,1964"})
    void endBeforeBeginIsNoDate(String begin, String end) {
        assertThat(MomentDate.of(begin, end)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"1965-02-30", "1965-13", "196", "19650820", "????-08-20", "1965-8-2", "in 1965"})
    void unreadableDateCountsAsAbsent(String unreadable) {
        assertThat(MomentDate.of(unreadable, null)).isEmpty();
        assertThat(MomentDate.of(unreadable, "1965-08")).contains(new MomentDate(1965, 1965, null));
        assertThat(MomentDate.of("1963-06-20", unreadable))
                .contains(new MomentDate(1963, 1963, LocalDate.of(1963, 6, 20)));
    }

    @ParameterizedTest
    @CsvSource({
            "1996-04,    ,           1968,       true",
            "1968-08-23, ,           1968,       false",
            "1968-08-23, ,           1968-08-22, true",
            "1968-08-23, ,           1968-08-23, false",
            "1968,       ,           1968-08-22, false",
            "1966,       1970,       1968,       false", // judged by its start
            ",           1970-01-02, 1968,       true", // the end is all that is known
            "1996,       ,           ,           false",
            ",           ,           1968,       false"})
    void startIsComparedAtThePrecisionBothShare(String begin, String end, String limit, boolean after) {
        assertThat(MomentDate.startsAfter(begin, end, limit)).isEqualTo(after);
    }
}

package com.curiosityengine.pipeline.music;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * When a moment happened, never more exact than the record. MusicBrainz gives a begin and an end, each a
 * year, a month or a day. A day is shown only if the record names one single day.
 *
 * @param endYear the same as {@code year} unless the record spans several years
 * @param day     null unless the record names one single day
 */
record MomentDate(int year, int endYear, LocalDate day) {

    private static final Pattern DATE = Pattern.compile("[0-9]{4}(-[0-9]{2}){0,2}");
    private static final int DAY_LENGTH = "1963-06-20".length();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

    /**
     * An unreadable date counts as absent.
     *
     * @return empty if both dates are absent, or if the end is before the begin
     */
    static Optional<MomentDate> of(String begin, String end) {
        String first = firstReadable(begin, end);
        String last = firstReadable(end, begin);
        if (first == null || isAfter(first, last)) {
            return Optional.empty();
        }
        // With only an end, the day is the last one it can have been, not the day it was.
        boolean oneDay = first.equals(begin) && first.equals(last) && first.length() == DAY_LENGTH;
        return Optional.of(new MomentDate(year(first), year(last), oneDay ? LocalDate.parse(first) : null));
    }

    /**
     * Whether something with these dates starts after the limit. Two dates are compared at the precision
     * they share: a year with a year, a day with a day. Without a begin, the end is all there is to go by.
     *
     * @return false if there is nothing to compare
     */
    static boolean startsAfter(String begin, String end, String limit) {
        String start = firstReadable(begin, end);
        return start != null && isReadable(limit) && isAfter(start, limit);
    }

    /** Whether the text is a real year, month or day. */
    static boolean isReadable(String date) {
        if (date == null || !DATE.matcher(date).matches()) {
            return false;
        }
        try {
            LocalDate.parse((date + "-01-01").substring(0, DAY_LENGTH));
            return true;
        } catch (DateTimeParseException e) {
            return false; // such as 30 February
        }
    }

    /** For use in a sentence: "on 20 June 1963", "in 1963" or "between 1966 and 1967". */
    String phrase() {
        if (day != null) {
            return "on " + label();
        }
        return year == endYear ? "in " + label() : "between " + year + " and " + endYear;
    }

    /** On its own: "20 June 1963", "1963" or "1966 to 1967". */
    String label() {
        if (day != null) {
            return DAY.format(day);
        }
        return year == endYear ? Integer.toString(year) : year + " to " + endYear;
    }

    private static String firstReadable(String date, String fallback) {
        if (isReadable(date)) {
            return date;
        }
        return isReadable(fallback) ? fallback : null;
    }

    private static boolean isAfter(String date, String other) {
        int shared = Math.min(date.length(), other.length());
        return date.substring(0, shared).compareTo(other.substring(0, shared)) > 0;
    }

    private static int year(String date) {
        return Integer.parseInt(date.substring(0, 4));
    }
}

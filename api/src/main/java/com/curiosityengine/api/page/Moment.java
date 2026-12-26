package com.curiosityengine.api.page;

/** Something musical that happened at a place. {@code on} is a day or only a year, as exact as the record is. */
record Moment(
        String kind,
        String text,
        String artistName,
        String artistQid,
        String title,
        String on,
        Source source) {
}

package com.curiosityengine.api.page;

import java.util.List;

/** A book about a place, or written by a person, as {@code relation} says. */
record Book(String title, List<String> authors, Integer firstPublishYear, String relation, Source source) {
}

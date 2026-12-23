package com.curiosityengine.pipeline.books;

import java.util.List;

/**
 * A work, meaning a book whatever its editions, as far as we show it.
 *
 * @param workKey          Open Library work ID, such as {@code OL28566W}
 * @param authors          at least one name
 * @param firstPublishYear null if Open Library has none
 * @param editions         how many editions Open Library knows; 0 if it does not say
 */
record Book(String workKey, String title, List<String> authors, Integer firstPublishYear, int editions) {}

package com.curiosityengine.pipeline.mediawiki;

import java.util.List;
import java.util.Set;

/**
 * One Commons {@code imageinfo} batch as received.
 *
 * @param pages   every page the response held for a requested name, in request order, including
 *                missing files (JSON with {@code "missing": true}), so raw can store what was received
 * @param missing the requested names that have no usable file in <em>this</em> response: the page is
 *                {@code missing} or {@code invalid}, has no {@code imageinfo}, or is absent altogether.
 *                Callers must not fall back to an older stored copy for these names.
 */
public record CommonsBatch(List<FetchedPage> pages, Set<String> missing) {

    public CommonsBatch {
        pages = List.copyOf(pages);
        missing = Set.copyOf(missing);
    }
}

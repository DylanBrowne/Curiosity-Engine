package com.curiosityengine.api.page;

import java.util.List;

/**
 * The page of a place or topic, with its fields in the order a page should show them. A part we do not have is null, a
 * list is empty. {@code source} covers what comes from Wikidata itself: the names, the description and the position.
 */
public record Page(
        String qid,
        String kind,
        String label,
        String description,
        Hook hook,
        Summary summary,
        Image image,
        List<Moment> music,
        List<Book> books,
        Location location,
        Visit visit,
        List<Link> connected,
        int connectedTotal,
        List<Neighbor> nearby,
        List<Trail> trails,
        Source source) {
}

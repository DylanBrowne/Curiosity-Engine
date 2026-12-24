package com.curiosityengine.pipeline.books;

import java.util.List;

/**
 * An item to find books for: a town or a person.
 *
 * @param relation what its books have to do with it: {@link #ABOUT_PLACE} for a town, {@link #WRITTEN_BY} for a
 *                 person
 * @param ids      what to ask Open Library for: the subject keys of a town, which is looked up by its name if it has
 *                 none, or the author IDs of a person, who has at least one
 */
record BookTarget(String qid, String relation, String label, List<String> ids) {

    static final String ABOUT_PLACE = "about_place";
    static final String WRITTEN_BY = "written_by";

    BookTarget {
        ids = List.copyOf(ids);
    }

    boolean isTown() {
        return relation.equals(ABOUT_PLACE);
    }
}

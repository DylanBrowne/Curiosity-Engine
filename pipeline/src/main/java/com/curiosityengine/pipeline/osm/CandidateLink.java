package com.curiosityengine.pipeline.osm;

import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/** A link before it is checked, so that its distance can be measured first. */
record CandidateLink(LinkKey key, SortedSet<FoundBy> foundBy) {

    CandidateLink {
        foundBy = Collections.unmodifiableSortedSet(new TreeSet<>(foundBy));
    }
}

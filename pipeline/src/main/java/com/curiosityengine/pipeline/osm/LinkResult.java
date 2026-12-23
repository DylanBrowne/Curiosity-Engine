package com.curiosityengine.pipeline.osm;

import java.util.List;

/** What one round of linking produced, held in memory until it is safe to write. */
record LinkResult(List<OsmLink> links, List<OsmFinding> findings) {

    LinkResult {
        links = List.copyOf(links);
        findings = List.copyOf(findings);
    }

    /** Places with at least one link that is shown. The drop guard compares this between runs. */
    int shownPlaces() {
        return (int) links.stream()
                .filter(link -> !link.heldBack())
                .map(link -> link.key().qid())
                .distinct()
                .count();
    }

    int heldBack() {
        return (int) links.stream().filter(OsmLink::heldBack).count();
    }
}

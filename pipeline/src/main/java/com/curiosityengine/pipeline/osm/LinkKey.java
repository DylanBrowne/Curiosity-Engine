package com.curiosityengine.pipeline.osm;

import java.util.Comparator;

/** A place and a feature, which together identify a link or a finding. Ordered as text, so runs compare. */
record LinkKey(String qid, String featureId) implements Comparable<LinkKey> {

    private static final Comparator<LinkKey> ORDER =
            Comparator.comparing(LinkKey::qid).thenComparing(LinkKey::featureId);

    @Override
    public int compareTo(LinkKey other) {
        return ORDER.compare(this, other);
    }
}

package com.curiosityengine.pipeline.staging;

/** The pipeline stage that rejected a record; part of the key of {@code ops.rejected_record}. */
public final class RejectionSource {

    public static final String WIKIDATA = "wikidata";
    public static final String WIKIPEDIA = "wikipedia";
    /** The full article. The same place can also be rejected for its introduction, in the same run. */
    public static final String WIKIPEDIA_ARTICLE = "wikipedia-article";
    public static final String COMMONS = "commons";

    private RejectionSource() {
    }
}

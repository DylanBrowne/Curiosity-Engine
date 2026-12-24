package com.curiosityengine.pipeline.staging;

/** The pipeline stage that rejected a record; part of the key of {@code ops.rejected_record}. */
public final class RejectionSource {

    public static final String WIKIDATA = "wikidata";
    public static final String WIKIPEDIA = "wikipedia";
    public static final String COMMONS = "commons";
    public static final String STORY = "story";

    private RejectionSource() {
    }
}

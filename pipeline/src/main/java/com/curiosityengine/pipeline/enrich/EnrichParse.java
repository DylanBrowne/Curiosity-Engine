package com.curiosityengine.pipeline.enrich;

/** Outcome of parsing one raw enrichment payload: a value, or a recorded rejection reason. */
public sealed interface EnrichParse<T> {

    record Parsed<T>(T value) implements EnrichParse<T> {}

    record Rejected<T>(String reason) implements EnrichParse<T> {}
}

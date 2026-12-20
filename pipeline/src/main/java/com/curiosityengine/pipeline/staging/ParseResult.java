package com.curiosityengine.pipeline.staging;

/** Outcome of parsing one raw entity: a usable place, or a rejection with a human-readable reason. */
public sealed interface ParseResult {

    record Parsed(StagedPlace place) implements ParseResult {}

    record Rejected(String qid, String reason) implements ParseResult {}
}

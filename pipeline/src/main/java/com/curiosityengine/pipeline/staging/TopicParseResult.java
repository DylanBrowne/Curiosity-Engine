package com.curiosityengine.pipeline.staging;

/** Outcome of parsing one raw entity as a topic: a usable topic, or a rejection with a human-readable reason. */
public sealed interface TopicParseResult {

    record Parsed(StagedTopic topic) implements TopicParseResult {}

    record Rejected(String qid, String reason) implements TopicParseResult {}
}

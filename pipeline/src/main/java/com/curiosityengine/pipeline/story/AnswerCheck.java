package com.curiosityengine.pipeline.story;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a reply of the picker, which should be {@code {"destination": true, "sentence": 3}}. Nothing is guessed: a
 * reply that is not of that form is rejected. Fields beyond these two are ignored.
 */
final class AnswerCheck {

    private static final JsonMapper MAPPER =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final StoryAnswer NOT_AN_OBJECT = new StoryAnswer.Rejected("story: not a JSON object");

    private AnswerCheck() {
    }

    /** @param sentenceCount how many sentences the picker was shown; they are numbered from 1 */
    static StoryAnswer check(String reply, int sentenceCount) {
        JsonNode answer;
        try {
            answer = MAPPER.readTree(reply);
        } catch (JacksonException notJson) {
            return NOT_AN_OBJECT;
        }
        if (!answer.isObject()) {
            return NOT_AN_OBJECT;
        }
        JsonNode destination = answer.get("destination");
        if (destination == null || !destination.isBoolean()) {
            return new StoryAnswer.Rejected("story: destination is not true or false");
        }
        if (!destination.booleanValue()) {
            return new StoryAnswer.None();
        }
        JsonNode sentence = answer.get("sentence");
        if (sentence == null) {
            return new StoryAnswer.Rejected("story: no sentence field");
        }
        if (sentence.isNull()) {
            return new StoryAnswer.None();
        }
        if (!sentence.isIntegralNumber() || !sentence.canConvertToInt()) {
            return new StoryAnswer.Rejected("story: sentence is not a whole number");
        }
        int sentenceNo = sentence.intValue();
        if (sentenceNo < 1 || sentenceNo > sentenceCount) {
            return new StoryAnswer.Rejected("story: sentence number out of range");
        }
        return new StoryAnswer.Hook(sentenceNo);
    }
}

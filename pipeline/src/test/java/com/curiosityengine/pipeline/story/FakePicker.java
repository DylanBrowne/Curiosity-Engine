package com.curiosityengine.pipeline.story;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A picker that says what the test tells it to. Unless told otherwise it picks the first sentence of every place.
 */
class FakePicker implements StoryPicker {

    /** What happens when a place is asked about. */
    @FunctionalInterface
    interface Reply {
        String to(StoryTarget target) throws NoAnswerException;
    }

    static final Reply NO_ANSWER = target -> {
        throw new NoAnswerException("timed out");
    };

    private final Map<String, Reply> replies = new HashMap<>();
    /** The QID of every request, attempts that got no answer included. */
    final List<String> asked = new ArrayList<>();
    String model = "fake-model";
    int promptVersion = 1;
    private Reply otherwise = pick(1);

    static Reply pick(int sentenceNo) {
        return says("{\"destination\": true, \"sentence\": %d}".formatted(sentenceNo));
    }

    static Reply says(String reply) {
        return target -> reply;
    }

    void reply(String qid, Reply reply) {
        replies.put(qid, reply);
    }

    void replyToAll(Reply reply) {
        replies.clear();
        otherwise = reply;
    }

    void reset() {
        replyToAll(pick(1));
        asked.clear();
        model = "fake-model";
        promptVersion = 1;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public int promptVersion() {
        return promptVersion;
    }

    @Override
    public String ask(StoryTarget target) throws NoAnswerException {
        asked.add(target.qid());
        return replies.getOrDefault(target.qid(), otherwise).to(target);
    }
}

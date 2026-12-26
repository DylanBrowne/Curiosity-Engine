package com.curiosityengine.pipeline.graph;

/**
 * One line of the file of written hooks (ADR 0011).
 *
 * @param text    the hook, or empty if whoever read the place's summary found no reason to go
 * @param basedOn the exact words of the summary the hook rests on, several passages joined with {@code " [...] "}
 */
record WrittenHook(String qid, String text, String basedOn) {

    boolean isEmpty() {
        return text.isEmpty();
    }
}

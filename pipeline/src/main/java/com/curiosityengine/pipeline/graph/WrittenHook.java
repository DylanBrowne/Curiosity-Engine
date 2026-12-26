package com.curiosityengine.pipeline.graph;

/**
 * One line of the file of written hooks (ADR 0011): what somebody found out by reading a place's summary.
 *
 * @param text    the hook, or empty if whoever read the place's summary found no reason to go
 * @param basedOn the exact words of the summary the hook rests on, several passages joined with {@code " [...] "}
 * @param suggest whether the app may lead there: one may legally go to the place or see it, and it is a destination at
 *                all (ADR 0012). A place with a hook always is.
 */
record WrittenHook(String qid, String text, String basedOn, boolean suggest) {

    boolean isEmpty() {
        return text.isEmpty();
    }
}

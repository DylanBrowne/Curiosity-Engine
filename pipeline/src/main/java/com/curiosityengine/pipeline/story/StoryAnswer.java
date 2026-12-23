package com.curiosityengine.pipeline.story;

/** What a reply of the picker says. */
sealed interface StoryAnswer {

    /** @param sentenceNo of the picked sentence, counted from 1 */
    record Hook(int sentenceNo) implements StoryAnswer {}

    /** No sentence: none is good enough, or nobody would be sent to the place. A normal answer. */
    record None() implements StoryAnswer {}

    /** @param reason a fixed text, so that rejections can be counted by it */
    record Rejected(String reason) implements StoryAnswer {}
}

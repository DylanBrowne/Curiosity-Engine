package com.curiosityengine.pipeline.story;

/**
 * A history hook as it is staged.
 *
 * @param sentence   word for word from the summary
 * @param sentenceNo its number in the summary, counted from 1
 * @param revisionId of the Wikipedia article that the place's summary is from now
 * @param sourceUrl  of that article
 */
record StoryHook(String qid, String sentence, int sentenceNo, long revisionId, String sourceUrl, String model,
        int promptVersion) {
}

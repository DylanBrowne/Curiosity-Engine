package com.curiosityengine.pipeline.story;

import com.curiosityengine.pipeline.raw.Hashing;
import java.util.List;

/**
 * A place to ask the picker about.
 *
 * @param description null if staging has none
 * @param revisionId  of the Wikipedia article that the sentences come from
 * @param sourceUrl   of that article
 * @param sentences   of its summary, in order
 */
record StoryTarget(String qid, String label, String description, long revisionId, String sourceUrl,
        List<String> sentences) {

    StoryTarget {
        sentences = List.copyOf(sentences);
    }

    /**
     * Hash of what the picker is shown: label, description and sentences. A place is asked again when it changes.
     * Each text is written with its length in front, so that no two inputs are written the same way.
     */
    String inputSha256() {
        StringBuilder input = new StringBuilder();
        append(input, label);
        append(input, description);
        sentences.forEach(sentence -> append(input, sentence));
        return Hashing.sha256(input.toString());
    }

    private static void append(StringBuilder input, String text) {
        if (text == null) {
            input.append('-');
        } else {
            input.append(text.length()).append(':').append(text);
        }
    }
}

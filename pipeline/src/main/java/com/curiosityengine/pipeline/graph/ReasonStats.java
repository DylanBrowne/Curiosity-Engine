package com.curiosityengine.pipeline.graph;

/**
 * What one graph build has to offer beyond the facts: reasons to go to its places, and books about its places and by
 * its topics.
 *
 * @param placesWithMoments curated places with at least one music moment
 * @param musicHooks        curated places whose main hook is a music moment
 * @param placesWithBooks   curated places with at least one book about them
 * @param topicsWithBooks   curated topics with at least one book they wrote
 * @param historyHooks      curated places whose main hook is a history sentence
 * @param unapprovedStories staged history hooks of curated places left out because their model and prompt version are
 *                          not the approved ones
 * @param staleStories      staged history hooks of curated places left out, though approved, because the sentence is no
 *                          longer in the summary, or there is no summary
 */
public record ReasonStats(int placesWithMoments, int musicHooks, int placesWithBooks, int topicsWithBooks,
        int historyHooks, int unapprovedStories, int staleStories) {}

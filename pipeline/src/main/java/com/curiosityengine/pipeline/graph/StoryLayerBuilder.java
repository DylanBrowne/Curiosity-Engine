package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.story.StoryProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Copies the history hooks of the places of the graph from {@code staging} to {@code curated}. Only hooks of the
 * approved picker are copied, and only while their sentence is part of the summary that is shown beside them.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: it runs in that of the build.
 */
@Component
class StoryLayerBuilder {

    /**
     * How many staged hooks of curated places were not copied. Each counts once: one that is both unapproved and stale
     * counts as unapproved.
     *
     * @param unapproved picked by another model or prompt version than the approved ones
     * @param stale      approved, but the sentence is no longer in the summary, or the place has none
     */
    record LeftOut(int unapproved, int stale) {}

    private static final String STAGED_HOOKS_OF_PLACES = """
            staging.story_hook h
            join curated.item i on i.qid = h.qid and i.kind = 'place'
            """;

    /** No hook matches an empty setting, because the left side always holds a slash. */
    private static final String APPROVED = "h.model || '/' || h.prompt_version = :approved";

    /** Compared as plain text: a sentence can hold {@code %} and {@code _}, which {@code like} would read as patterns. */
    private static final String IN_SUMMARY = """
            exists (select 1 from curated.item_summary s
                    where s.qid = h.qid and strpos(s.extract, h.sentence) > 0)
            """;

    private final JdbcClient jdbc;
    private final StoryProperties props;

    StoryLayerBuilder(JdbcClient jdbc, StoryProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    /** Empties the table. Call it before the items are deleted, because the hooks reference them. */
    void clear() {
        jdbc.sql("delete from curated.story_hook").update();
    }

    /** Fills the empty table. Call it after the items and their summaries, because they decide what is copied. */
    void rebuild() {
        jdbc.sql("""
                insert into curated.story_hook (qid, sentence, source_url, revision_id, license)
                select h.qid, h.sentence, h.source_url, h.revision_id, h.license
                from %s
                where %s and %s
                """.formatted(STAGED_HOOKS_OF_PLACES, APPROVED, IN_SUMMARY))
                .param("approved", props.approvedPicker())
                .update();
    }

    /** What {@link #rebuild} does not copy. Call it after the items and their summaries, like that. */
    LeftOut leftOut() {
        return jdbc.sql("""
                select count(*) filter (where not (%2$s)) as unapproved,
                       count(*) filter (where %2$s and not %3$s) as stale
                from %1$s
                """.formatted(STAGED_HOOKS_OF_PLACES, APPROVED, IN_SUMMARY))
                .param("approved", props.approvedPicker())
                .query((rs, n) -> new LeftOut(rs.getInt("unapproved"), rs.getInt("stale")))
                .single();
    }
}

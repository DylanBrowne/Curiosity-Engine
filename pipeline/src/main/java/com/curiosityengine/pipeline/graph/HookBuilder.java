package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Chooses each place's main hook, the one sentence an app shows first, from what is already in {@code curated}. A
 * place without a reason to go there gets none.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: both steps run in that of the build.
 */
@Component
class HookBuilder {

    private final JdbcClient jdbc;

    HookBuilder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empties the table. Call it before the items are deleted, because the hooks reference them. */
    void clear() {
        jdbc.sql("delete from curated.place_hook").update();
    }

    /**
     * Fills the empty table. Call it after the music and story layers are built. A place's hook is the first of these
     * that it has: its first release or session whose artist is in the graph, because a known name says more to a
     * visitor; its history sentence, so that an obscure session does not hide a good story; its first music moment.
     */
    void rebuild() {
        jdbc.sql("""
                insert into curated.place_hook (qid, kind, text, source_url, license)
                select distinct on (c.qid) c.qid, c.kind, c.text, c.source_url, c.license
                from (
                    select qid, 'music' as kind, text, source_url, license, position,
                           case when kind in ('release', 'session') and artist_qid is not null then 1 else 3 end
                               as preference
                    from curated.music_moment
                    union all
                    select qid, 'history', sentence, source_url, license, 1 as position, 2 as preference
                    from curated.story_hook
                ) c
                order by c.qid, c.preference, c.position
                """).update();
    }
}

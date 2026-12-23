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
     * Fills the empty table. Call it after the music layer is built. A place's hook is its first release or session
     * whose artist is in the graph, because a known name says more to a visitor. Without one, it is the first moment.
     */
    void rebuild() {
        jdbc.sql("""
                insert into curated.place_hook (qid, kind, text, source_url, license)
                select distinct on (m.qid) m.qid, 'music', m.text, m.source_url, m.license
                from curated.music_moment m
                order by m.qid,
                         (m.kind in ('release', 'session') and m.artist_qid is not null) desc,
                         m.position
                """).update();
    }
}

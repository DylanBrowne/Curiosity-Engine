package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Chooses each place's main hook, the one sentence an app shows first, from what is already in {@code curated}. Only
 * a place in {@code curated.suggestion} gets one, and only if there is a reason to go there.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: both steps run in that of the build.
 */
@Component
class HookBuilder {

    private final JdbcClient jdbc;
    private final GraphProperties props;

    HookBuilder(JdbcClient jdbc, GraphProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    /** Empties the table. Call it before the items are deleted, because the hooks reference them. */
    void clear() {
        jdbc.sql("delete from curated.place_hook").update();
    }

    /**
     * Fills the empty table. Call it after the music and story layers are built and the suggestions are chosen.
     *
     * <p>A place's music hook is a release or session by an artist people can look up, one whose item has an English
     * Wikipedia article: a name nobody knows is no reason to go. The best known artist wins, by the number of
     * sitelinks, then the earlier moment. A place without such a moment gets its history sentence, if it has one.
     *
     * <p>If the record names the day, the hook says that the artist played there then. At a studio or a radio station
     * nobody played to an audience, so the moment's own text stays.
     */
    void rebuild() {
        jdbc.sql("""
                insert into curated.place_hook (qid, kind, text, source_url, license)
                select distinct on (c.qid) c.qid, c.kind, c.text, c.source_url, c.license
                from (
                    select m.qid, 'music' as kind,
                           case
                               when m.happened_on is null or p.instance_of && cast(:studios as text[]) then m.text
                               else m.artist_name || ' played here on '
                                    || to_char(m.happened_on, 'FMDD FMMonth YYYY') || '.'
                                    || case when m.kind = 'release'
                                           then ' You can still hear that show on “' || m.title || '”.'
                                           else ''
                                       end
                           end as text,
                           m.source_url, m.license, 1 as preference, coalesce(t.sitelinks, 0) as sitelinks, m.position
                    from curated.music_moment m
                    join staging.place p on p.qid = m.qid
                    join curated.item artist on artist.qid = m.artist_qid and artist.wikipedia_en_title is not null
                    left join staging.topic t on t.qid = m.artist_qid
                    where m.kind in ('release', 'session')
                    union all
                    select qid, 'history', sentence, source_url, license, 2 as preference, 0, 1
                    from curated.story_hook
                ) c
                join curated.suggestion s on s.qid = c.qid
                order by c.qid, c.preference, c.sitelinks desc, c.position
                """)
                .param("studios", props.studioTypes().toArray(String[]::new))
                .update();
    }
}

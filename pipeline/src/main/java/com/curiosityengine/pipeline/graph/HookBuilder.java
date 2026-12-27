package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.WrittenHookCheck.Problem;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Chooses each place's main hook, the one or two sentences an app shows first: from the {@link WrittenHookFile},
 * or else from what is already in {@code curated}. Only a place in {@code curated.suggestion} gets one, and only if there is a
 * reason to go there.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: every step runs in that of the build.
 */
@Component
class HookBuilder {

    private final JdbcClient jdbc;
    private final GraphProperties props;
    private final WrittenHookFile writtenHooks;

    HookBuilder(JdbcClient jdbc, GraphProperties props, WrittenHookFile writtenHooks) {
        this.jdbc = jdbc;
        this.props = props;
        this.writtenHooks = writtenHooks;
    }

    /** Empties the table. Call it before the items are deleted, because the hooks reference them. */
    void clear() {
        jdbc.sql("delete from curated.place_hook").update();
    }

    /**
     * Fills the empty table, and marks the suggestions that have a hook. Call it after the music layer is
     * built and the suggestions are chosen.
     *
     * @param notRead places that are not suggested only because nobody has read about them
     */
    WrittenHookStats rebuild(List<String> notRead) {
        insertMusic();
        WrittenHookStats written = insertWritten(notRead);
        jdbc.sql("update curated.suggestion set has_hook = true where qid in (select qid from curated.place_hook)")
                .update();
        return written;
    }

    /**
     * A place's music hook is a release or session by an artist people can look up, one whose item has an English
     * Wikipedia article: a name nobody knows is no reason to go. The best known artist wins, by the number of
     * sitelinks, then the moment ranked first.
     *
     * <p>If the record names the day, the hook says that the artist played there then, under the name of the artist's
     * item: a joint credit can name people by last name only. At a studio or a radio station nobody played to an
     * audience, so the moment's own text stays. So does that of a release that was only partly recorded at the place.
     */
    private void insertMusic() {
        jdbc.sql("""
                insert into curated.place_hook (qid, kind, text, source_url, license)
                select distinct on (m.qid) m.qid, 'music',
                       case
                           when m.happened_on is null or p.instance_of && cast(:studios as text[]) then m.text
                           -- Only a release the text says was recorded here gets the new wording. Asking for that,
                           -- and not for "partly", leaves a true sentence if MomentBuilder's wording changes.
                           when m.kind = 'release' and m.text not like '% was recorded here on %' then m.text
                           else artist.label || ' played here on '
                                || to_char(m.happened_on, 'FMDD FMMonth YYYY') || '.'
                                || case when m.kind = 'release'
                                       then ' You can still hear that show on “' || m.title || '”.'
                                       else ''
                                   end
                       end,
                       m.source_url, m.license
                from curated.music_moment m
                join curated.suggestion s on s.qid = m.qid
                join staging.place p on p.qid = m.qid
                join curated.item artist on artist.qid = m.artist_qid and artist.wikipedia_en_title is not null
                left join staging.topic t on t.qid = m.artist_qid
                where m.kind in ('release', 'session')
                order by m.qid, coalesce(t.sitelinks, 0) desc, m.position
                """)
                .param("studios", props.studioTypes().toArray(String[]::new))
                .update();
    }

    /**
     * A place gets the written hook if that fits the place's current article, also instead of a music hook: whoever wrote
     * one for such a place found that the music is no reason to go there. The moments stay on the page.
     */
    private WrittenHookStats insertWritten(List<String> notRead) {
        List<WrittenHook> fitting = new ArrayList<>();
        SortedMap<Problem, List<String>> leftOut = new TreeMap<>();
        List<String> withoutLine = new ArrayList<>(notRead);
        for (Suggested place : suggestedWithSummary()) {
            Optional<WrittenHook> line = writtenHooks.line(place.qid());
            if (line.isEmpty()) {
                if (!place.hasHook()) {
                    withoutLine.add(place.qid());
                }
            } else if (!line.get().isEmpty()) {
                Optional<Problem> problem = WrittenHookCheck.problem(line.get(), place.label(), place.summary(), place.article());
                if (problem.isPresent()) {
                    leftOut.computeIfAbsent(problem.get(), p -> new ArrayList<>()).add(place.qid());
                } else {
                    fitting.add(line.get());
                }
            }
        }
        insert(fitting);
        return new WrittenHookStats(fitting.size(), leftOut, withoutLine);
    }

    /**
     * A suggested place with a summary.
     *
     * @param article the full article, null if none is stored
     * @param hasHook whether it has a hook about music
     */
    private record Suggested(String qid, String label, String summary, String article, boolean hasHook) {}

    private List<Suggested> suggestedWithSummary() {
        return jdbc.sql("""
                select i.qid, i.label, m.extract as summary, a.full_text as article,
                       exists (select 1 from curated.place_hook h where h.qid = s.qid) as has_hook
                from curated.suggestion s
                join curated.item i on i.qid = s.qid
                join curated.item_summary m on m.qid = s.qid
                left join staging.wikipedia_article a on a.qid = s.qid
                """).query(Suggested.class).list();
    }

    /** A written hook is a changed version of the article that the summary is from, so it has the same source and license. */
    private void insert(List<WrittenHook> hooks) {
        jdbc.sql("""
                insert into curated.place_hook (qid, kind, text, source_url, license)
                select h.qid, 'written', h.text, m.source_url, m.license
                from unnest(cast(:qids as text[]), cast(:texts as text[])) as h(qid, text)
                join curated.item_summary m on m.qid = h.qid
                on conflict (qid) do update set kind = excluded.kind, text = excluded.text,
                    source_url = excluded.source_url, license = excluded.license
                """)
                .param("qids", hooks.stream().map(WrittenHook::qid).toArray(String[]::new))
                .param("texts", hooks.stream().map(WrittenHook::text).toArray(String[]::new))
                .update();
    }
}

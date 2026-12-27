package com.curiosityengine.pipeline.raw;

import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Append-only store of Wikipedia pages exactly as received. Introductions and full articles have the same shape and the
 * same rules, and a table each, because the same page is fetched as both and often in different revisions.
 */
@Repository
public class RawWikipediaRepository {

    /** How much of a page was fetched, and where it is stored. */
    public enum Text {
        INTRODUCTION("raw.wikipedia_page"),
        ARTICLE("raw.wikipedia_article");

        private final String tableName;

        Text(String tableName) {
            this.tableName = tableName;
        }
    }

    private final JdbcClient jdbc;

    public RawWikipediaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Stores the page unless an identical payload for the same requested title is already stored.
     * The license column takes its table default, {@code CC-BY-SA-4.0}.
     *
     * @return true if a new row was inserted (new page, or the article changed upstream)
     */
    public boolean insertIfNew(Text text, FetchedPage page, long runId) {
        int inserted = jdbc.sql("""
                insert into %s (title, payload, payload_sha256, source_url, fetched_at, run_id)
                values (:title, cast(:payload as jsonb), :sha, :url, :fetchedAt, :runId)
                on conflict (title, payload_sha256) do nothing""".formatted(text.tableName))
                .param("title", page.requestedTitle())
                .param("payload", page.json())
                .param("sha", Hashing.sha256(page.json()))
                .param("url", page.sourceUrl())
                .param("fetchedAt", Timestamp.from(page.fetchedAt()))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /**
     * The highest stored revision ({@code lastrevid}) per requested title. Titles with no stored row,
     * or only rows without a revision (a missing page), are left out.
     */
    public Map<String, Long> latestRevisions(Text text, Collection<String> titles) {
        if (titles.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> revisions = new HashMap<>();
        jdbc.sql("""
                select title, max(lastrevid) as rev
                from %s
                where title = any(:titles) and lastrevid is not null
                group by title""".formatted(text.tableName))
                .param("titles", titles.toArray(String[]::new))
                .query((rs, rowNum) -> {
                    revisions.put(rs.getString("title"), rs.getLong("rev"));
                    return null;
                })
                .list();
        return revisions;
    }

    /**
     * The payload to derive staging from, per requested title, chosen by the rule in {@link LatestPayloads}.
     * Titles with no stored row are left out.
     *
     * @return requested title to payload as JSON text
     */
    public Map<String, String> latestPayloads(Text text, Collection<String> titles) {
        return LatestPayloads.read(jdbc, text.tableName, "title", titles);
    }
}

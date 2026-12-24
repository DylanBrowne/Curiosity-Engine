package com.curiosityengine.pipeline.raw;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/**
 * Append-only store of JSON records from sources without revision numbers.
 *
 * <p>A record gets a new row whenever its content differs from the latest row of its key, so one that
 * changes and changes back gets three rows. Content is compared as {@link CanonicalJson}; what is stored
 * is the payload as received. "Latest" is the order of {@link LatestPayloads}.
 */
@Repository
public class RawJsonStore {

    /** The tables of this shape, each with the license of what it holds; {@code none-named} if none was given. */
    public enum Table {
        MUSICBRAINZ_VENUE("raw.musicbrainz_venue", "CC0-1.0"),
        MUSICBRAINZ_RELEASE("raw.musicbrainz_release", "CC0-1.0"),
        OPENLIBRARY_RESULT("raw.openlibrary_result", "none-named");

        private final String tableName;
        private final String license;

        Table(String tableName, String license) {
            this.tableName = tableName;
            this.license = license;
        }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public RawJsonStore(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * Stores the record unless its content is the same as that of its key's latest row.
     *
     * @return true if a new row was inserted
     */
    public boolean insertIfChanged(Table table, FetchedJson fetched, long runId) {
        int inserted = jdbc.sql("""
                insert into %1$s (key, payload, payload_sha256, source_url, license, fetched_at, run_id)
                select :key, cast(:payload as jsonb), :sha, :url, :license, :fetchedAt, :runId
                where cast(:sha as text) is distinct from (
                    select payload_sha256 from %1$s
                    where key = :key
                    order by lastrevid desc nulls last, fetched_at desc, id desc
                    limit 1)""".formatted(table.tableName))
                .param("key", fetched.key())
                .param("payload", fetched.json())
                .param("sha", Hashing.sha256(CanonicalJson.of(mapper, fetched.json())))
                .param("url", fetched.sourceUrl())
                .param("license", table.license)
                .param("fetchedAt", Timestamp.from(fetched.fetchedAt()))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /** @return key to the payload of its latest row; keys with no stored row are left out */
    public Map<String, String> latestPayloads(Table table, Collection<String> keys) {
        return LatestPayloads.read(jdbc, table.tableName, "key", keys);
    }
}

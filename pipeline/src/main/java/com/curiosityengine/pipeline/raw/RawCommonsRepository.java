package com.curiosityengine.pipeline.raw;

import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Append-only store of Commons file metadata exactly as received ({@code raw.commons_file}).
 *
 * <p>The dedupe hash covers the page JSON <em>without</em> {@code touched} (page_touched): it moves on
 * purges, links updates and template cascades with no change to what we display, and would otherwise
 * add a row per bump. The stored payload keeps {@code touched}; {@code lastrevid} still marks revisions.
 */
@Repository
public class RawCommonsRepository {

    private static final String TOUCHED = "touched";

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public RawCommonsRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * Stores the file metadata unless an identical payload for the same file name is already stored.
     * A missing file is stored too, with a null license.
     *
     * @return true if a new row was inserted (new file, or its metadata changed upstream)
     */
    public boolean insertIfNew(FetchedPage page, long runId) {
        int inserted = jdbc.sql("""
                insert into raw.commons_file
                    (file_name, payload, payload_sha256, source_url, license, fetched_at, run_id)
                values (:name, cast(:payload as jsonb), :sha, :url, :license, :fetchedAt, :runId)
                on conflict (file_name, payload_sha256) do nothing""")
                .param("name", page.requestedTitle())
                .param("payload", page.json())
                .param("sha", Hashing.sha256(stableJson(page.json())))
                .param("url", page.sourceUrl())
                .param("license", license(page.json()))
                .param("fetchedAt", Timestamp.from(page.fetchedAt()))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /**
     * The payload to derive staging from, per file name: highest {@code lastrevid} first (rows without
     * a revision last), then newest fetch, then highest id. Files with no stored row are left out.
     *
     * @return file name to payload as JSON text
     */
    public Map<String, String> latestPayloads(Collection<String> fileNames) {
        if (fileNames.isEmpty()) {
            return Map.of();
        }
        Map<String, String> payloads = new HashMap<>();
        jdbc.sql("""
                select distinct on (file_name) file_name, payload::text as payload
                from raw.commons_file
                where file_name = any(:names)
                order by file_name, lastrevid desc nulls last, fetched_at desc, id desc""")
                .param("names", fileNames.toArray(String[]::new))
                .query((rs, rowNum) -> {
                    payloads.put(rs.getString("file_name"), rs.getString("payload"));
                    return null;
                })
                .list();
        return payloads;
    }

    /** The page JSON with the volatile {@code touched} field removed, for hashing only. */
    private String stableJson(String json) {
        JsonNode page = mapper.readTree(json);
        if (page instanceof ObjectNode object && object.has(TOUCHED)) {
            object.remove(TOUCHED);
            return mapper.writeValueAsString(object);
        }
        return json;
    }

    /** The {@code License} code from {@code imageinfo[0].extmetadata}, or null if the payload has none. */
    private String license(String json) {
        JsonNode value = mapper.readTree(json).path("imageinfo").path(0).path("extmetadata").path("License")
                .path("value");
        return value.isString() ? value.asString() : null;
    }
}

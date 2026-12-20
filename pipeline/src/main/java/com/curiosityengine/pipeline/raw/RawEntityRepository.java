package com.curiosityengine.pipeline.raw;

import com.curiosityengine.pipeline.wikidata.FetchedEntity;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.util.HexFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only store of entities exactly as received ({@code raw.wikidata_entity}). */
@Repository
public class RawEntityRepository {

    static final String WIKIDATA_LICENSE = "CC0-1.0";

    private final JdbcClient jdbc;

    public RawEntityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Stores the entity unless an identical payload for the same QID is already stored.
     *
     * @return true if a new row was inserted (new item, or the item changed upstream)
     */
    public boolean insertIfNew(FetchedEntity entity, String regionCode, long runId) {
        int inserted = jdbc.sql("""
                insert into raw.wikidata_entity
                    (qid, region_code, payload, payload_sha256, source_url, license, fetched_at, run_id)
                values (:qid, :region, cast(:payload as jsonb), :sha, :url, :license, :fetchedAt, :runId)
                on conflict (qid, payload_sha256) do nothing""")
                .param("qid", entity.qid())
                .param("region", regionCode)
                .param("payload", entity.json())
                .param("sha", sha256(entity.json()))
                .param("url", entity.sourceUrl())
                .param("license", WIKIDATA_LICENSE)
                .param("fetchedAt", Timestamp.from(entity.fetchedAt()))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /**
     * Hash of the entity JSON as serialised by the client (not the stored jsonb, which reorders keys).
     * The payload includes {@code lastrevid}, so every new Wikidata revision, including a revert to
     * old content, hashes differently and gets its own row.
     */
    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}

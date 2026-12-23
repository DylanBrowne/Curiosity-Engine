package com.curiosityengine.pipeline.raw;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Append-only store of OpenStreetMap extracts and features ({@code raw.osm_extract},
 * {@code raw.osm_feature}).
 *
 * <p>An OSM version does not move when only a feature's outline does, so a feature gets a new row
 * whenever its content differs from its latest row. A feature that changes and changes back therefore
 * gets three rows. "Latest" here uses the same order as {@link LatestPayloads}, and the two must agree:
 * otherwise the row compared against would not be the row staging is derived from.
 *
 * <p>The license column of both tables takes its default, {@code ODbL-1.0}.
 */
@Repository
public class RawOsmRepository {

    private final JdbcClient jdbc;

    public RawOsmRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records that a region used an extract file. An existing row is left as it is.
     *
     * @return the ID of the new row, or of the row this region already has for this URL and checksum
     */
    public long recordExtract(String regionCode, URI sourceUrl, String md5, Instant snapshotAt, Instant fetchedAt,
            long runId) {
        jdbc.sql("""
                insert into raw.osm_extract (region_code, source_url, md5, snapshot_at, fetched_at, run_id)
                values (:region, :url, :md5, :snapshotAt, :fetchedAt, :runId)
                on conflict (region_code, source_url, md5) do nothing""")
                .param("region", regionCode)
                .param("url", sourceUrl.toString())
                .param("md5", md5)
                .param("snapshotAt", Timestamp.from(snapshotAt))
                .param("fetchedAt", Timestamp.from(fetchedAt))
                .param("runId", runId)
                .update();
        return jdbc.sql("""
                select id from raw.osm_extract
                where region_code = :region and source_url = :url and md5 = :md5""")
                .param("region", regionCode)
                .param("url", sourceUrl.toString())
                .param("md5", md5)
                .query(Long.class)
                .single();
    }

    /**
     * Stores the feature unless its payload is the same as that of the feature's latest row.
     *
     * @param featureId {@code n}, {@code w} or {@code r} followed by the OSM number
     * @param payload the GeoJSON feature as osmium wrote it; {@code properties.@version} is required
     * @param fetchedAt when the extract holding this feature was obtained
     * @return true if a new row was inserted
     */
    public boolean insertIfChanged(String featureId, String payload, long extractId, URI sourceUrl, Instant fetchedAt,
            long runId) {
        int inserted = jdbc.sql("""
                insert into raw.osm_feature
                    (feature_id, payload, payload_sha256, extract_id, source_url, fetched_at, run_id)
                select :featureId, cast(:payload as jsonb), :sha, :extractId, :url, :fetchedAt, :runId
                where cast(:sha as text) is distinct from (
                    select payload_sha256 from raw.osm_feature
                    where feature_id = :featureId
                    order by lastrevid desc nulls last, fetched_at desc, id desc
                    limit 1)""")
                .param("featureId", featureId)
                .param("payload", payload)
                .param("sha", Hashing.sha256(payload))
                .param("extractId", extractId)
                .param("url", sourceUrl.toString())
                .param("fetchedAt", Timestamp.from(fetchedAt))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /**
     * The URLs of the other extract files a region has used, each once, sorted. The current file's URL
     * is left out, even where the region also used it with another checksum.
     */
    public List<URI> otherExtractUrls(String regionCode, long currentExtractId) {
        return jdbc.sql("""
                select distinct source_url from raw.osm_extract
                where region_code = :region
                  and source_url <> (select source_url from raw.osm_extract where id = :current)
                order by source_url""")
                .param("region", regionCode)
                .param("current", currentExtractId)
                .query(String.class)
                .list()
                .stream()
                .map(URI::create)
                .toList();
    }
}

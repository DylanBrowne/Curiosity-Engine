package com.curiosityengine.pipeline.raw;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Reads the payload staging is derived from: per key, the latest row of an append-only raw table.
 *
 * <p>"Latest" means highest {@code lastrevid} first (rows without a revision last), then newest
 * fetch, then highest id. Preferring the highest revision keeps a legacy row or a late-stored older
 * fetch from beating the current content. Every raw table must pick its staging row by this one
 * rule, which is why it lives here and not in each repository.
 */
final class LatestPayloads {

    private LatestPayloads() {}

    /**
     * @param table raw table with {@code payload}, {@code lastrevid}, {@code fetched_at} and {@code id}
     *     columns; a code constant, never external input
     * @param keyColumn the table's text key column; a code constant, never external input
     * @return key to payload as JSON text; keys with no stored row are left out
     */
    static Map<String, String> read(JdbcClient jdbc, String table, String keyColumn, Collection<String> keys) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, String> payloads = new HashMap<>();
        jdbc.sql("""
                select distinct on (%1$s) %1$s as key, payload::text as payload
                from %2$s
                where %1$s = any(:keys)
                order by %1$s, lastrevid desc nulls last, fetched_at desc, id desc""".formatted(keyColumn, table))
                .param("keys", keys.toArray(String[]::new))
                .query((rs, rowNum) -> payloads.put(rs.getString("key"), rs.getString("payload")))
                .list();
        return payloads;
    }
}

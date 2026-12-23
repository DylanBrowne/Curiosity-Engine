package com.curiosityengine.pipeline.music;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads the venues to look up, and writes what was chosen for their places ({@code staging.music_moment},
 * {@code staging.venue_end}).
 */
@Repository
class StagedMusicRepository {

    private static final Logger log = LoggerFactory.getLogger(StagedMusicRepository.class);

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    StagedMusicRepository(PlatformTransactionManager txManager, JdbcClient jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    /**
     * The region's places that are not retired and have a MusicBrainz place ID (P1004), each with all of its IDs.
     * Places and IDs are sorted, so that every run asks for them in the same order.
     */
    SortedMap<String, List<String>> venues(String regionCode) {
        SortedMap<String, List<String>> venues = new TreeMap<>();
        jdbc.sql("""
                select p.qid, i.value
                from staging.place p
                join staging.place_external_id i on i.qid = p.qid and i.property = 'P1004'
                where p.region_code = :region and p.retired_at is null
                order by p.qid, i.value""")
                .param("region", regionCode)
                .query(rs -> {
                    venues.computeIfAbsent(rs.getString("qid"), qid -> new ArrayList<>()).add(rs.getString("value"));
                });
        return venues;
    }

    /** How many of the region's current places have a moment, from the last successful write. */
    int placesWithMoments(String regionCode) {
        return jdbc.sql("""
                select count(distinct m.qid)
                from staging.music_moment m
                join staging.place p on p.qid = m.qid
                where p.region_code = :region and p.retired_at is null""")
                .param("region", regionCode)
                .query(Integer.class)
                .single();
    }

    /**
     * Makes staging hold exactly these moments and closing dates for the region, or changes nothing if any part
     * fails. A row whose data is the same is left alone: it keeps its {@code source_run_id} and
     * {@code updated_at}.
     *
     * @param moments    the chosen moments by place, best first. A place that is not in it loses its moments.
     * @param artistQids the Wikidata items of artists by MusicBrainz ID. An artist without one stays plain text.
     * @param ends       the closing dates by place. A place that is not in it loses its closing date.
     * @return how many moments and closing dates were inserted, changed or deleted
     * @throws IllegalArgumentException if a place given is not one of the region's; nothing is written then
     */
    int replace(String regionCode, Map<String, List<Moment>> moments, Map<String, String> artistQids,
            Map<String, VenueEnd> ends, long runId) {
        SortedSet<String> qids = new TreeSet<>(moments.keySet());
        qids.addAll(ends.keySet());
        requirePlacesOf(regionCode, qids);

        List<MomentRow> momentRows = momentRows(moments, artistQids);
        List<EndRow> endRows = new TreeMap<>(ends).entrySet().stream()
                .map(entry -> new EndRow(entry.getKey(), entry.getValue()))
                .toList();
        Written written = tx.execute(status -> {
            int deleted = deleteOtherMoments(regionCode, momentRows) + deleteOtherEnds(regionCode, endRows);
            int changed = upsertMoments(momentRows, runId) + upsertEnds(endRows, runId);
            return new Written(changed, deleted);
        });
        log.info("Region {}: {} music moments and closing dates inserted or changed, {} deleted",
                regionCode, written.changed(), written.deleted());
        return written.changed() + written.deleted();
    }

    private record Written(int changed, int deleted) {}

    /** @param artistQid null if the moment has no artist, or the artist has no Wikidata item */
    private record MomentRow(String qid, int position, Moment moment, String artistQid) {}

    private record EndRow(String qid, VenueEnd end) {}

    /** Writing for another region's place would go unnoticed until that region's next run deleted it. */
    private void requirePlacesOf(String regionCode, SortedSet<String> qids) {
        List<String> others = jdbc.sql("""
                select given.qid
                from unnest(cast(:qids as text[])) as given(qid)
                where not exists (select 1 from staging.place p
                                  where p.qid = given.qid and p.region_code = :region)
                order by given.qid""")
                .param("qids", qids.toArray(String[]::new))
                .param("region", regionCode)
                .query(String.class)
                .list();
        if (!others.isEmpty()) {
            throw new IllegalArgumentException("not places of region " + regionCode + ": " + others);
        }
    }

    private static List<MomentRow> momentRows(Map<String, List<Moment>> moments, Map<String, String> artistQids) {
        List<MomentRow> rows = new ArrayList<>();
        new TreeMap<>(moments).forEach((qid, ofPlace) -> {
            int position = 1;
            for (Moment moment : ofPlace) {
                String artistQid = moment.credit() == null ? null : artistQids.get(moment.credit().artistMbid());
                rows.add(new MomentRow(qid, position++, moment, artistQid));
            }
        });
        return rows;
    }

    /** Also deletes those of places retired since. */
    private int deleteOtherMoments(String regionCode, List<MomentRow> rows) {
        return jdbc.sql("""
                delete from staging.music_moment m
                using staging.place p
                where p.qid = m.qid and p.region_code = :region
                  and (m.qid, m.position) not in
                      (select * from unnest(cast(:qids as text[]), cast(:positions as int[])))""")
                .param("region", regionCode)
                .param("qids", texts(rows, MomentRow::qid))
                .param("positions", rows.stream().map(MomentRow::position).toArray(Integer[]::new))
                .update();
    }

    private int deleteOtherEnds(String regionCode, List<EndRow> rows) {
        return jdbc.sql("""
                delete from staging.venue_end e
                using staging.place p
                where p.qid = e.qid and p.region_code = :region and e.qid <> all(cast(:qids as text[]))""")
                .param("region", regionCode)
                .param("qids", texts(rows, EndRow::qid))
                .update();
    }

    private int upsertMoments(List<MomentRow> rows, long runId) {
        return jdbc.sql("""
                insert into staging.music_moment (qid, position, kind, artist_name, artist_mbid, artist_qid, title,
                                                  happened_on, happened_year, text, source_url,
                                                  source_run_id, updated_at)
                select m.qid, m.position, m.kind, m.artist_name, m.artist_mbid, m.artist_qid, m.title,
                       cast(m.happened_on as date), m.happened_year, m.text, m.source_url, :runId, now()
                from unnest(cast(:qids as text[]), cast(:positions as int[]), cast(:kinds as text[]),
                            cast(:artistNames as text[]), cast(:artistMbids as text[]), cast(:artistQids as text[]),
                            cast(:titles as text[]), cast(:days as text[]), cast(:years as int[]),
                            cast(:texts as text[]), cast(:sourceUrls as text[]))
                     as m(qid, position, kind, artist_name, artist_mbid, artist_qid, title, happened_on,
                          happened_year, text, source_url)
                on conflict (qid, position) do update set
                    kind = excluded.kind, artist_name = excluded.artist_name, artist_mbid = excluded.artist_mbid,
                    artist_qid = excluded.artist_qid, title = excluded.title, happened_on = excluded.happened_on,
                    happened_year = excluded.happened_year, text = excluded.text, source_url = excluded.source_url,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (music_moment.kind, music_moment.artist_name, music_moment.artist_mbid,
                       music_moment.artist_qid, music_moment.title, music_moment.happened_on,
                       music_moment.happened_year, music_moment.text, music_moment.source_url)
                      is distinct from
                      (excluded.kind, excluded.artist_name, excluded.artist_mbid,
                       excluded.artist_qid, excluded.title, excluded.happened_on,
                       excluded.happened_year, excluded.text, excluded.source_url)""")
                .param("qids", texts(rows, MomentRow::qid))
                .param("positions", rows.stream().map(MomentRow::position).toArray(Integer[]::new))
                .param("kinds", texts(rows, row -> row.moment().kind().name().toLowerCase(Locale.ROOT)))
                .param("artistNames", texts(rows, row -> artist(row, Credit::artistName)))
                .param("artistMbids", texts(rows, row -> artist(row, Credit::artistMbid)))
                .param("artistQids", texts(rows, MomentRow::artistQid))
                .param("titles", texts(rows, row -> row.moment().title()))
                .param("days", texts(rows, StagedMusicRepository::day))
                .param("years", rows.stream().map(StagedMusicRepository::year).toArray(Integer[]::new))
                .param("texts", texts(rows, row -> row.moment().text()))
                .param("sourceUrls", texts(rows, row -> row.moment().sourceUrl()))
                .param("runId", runId)
                .update();
    }

    private int upsertEnds(List<EndRow> rows, long runId) {
        return jdbc.sql("""
                insert into staging.venue_end (qid, ended_on, source_url, source_run_id, updated_at)
                select e.qid, e.ended_on, e.source_url, :runId, now()
                from unnest(cast(:qids as text[]), cast(:endedOn as text[]), cast(:sourceUrls as text[]))
                     as e(qid, ended_on, source_url)
                on conflict (qid) do update set
                    ended_on = excluded.ended_on, source_url = excluded.source_url,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (venue_end.ended_on, venue_end.source_url)
                      is distinct from (excluded.ended_on, excluded.source_url)""")
                .param("qids", texts(rows, EndRow::qid))
                .param("endedOn", texts(rows, row -> row.end().endedOn()))
                .param("sourceUrls", texts(rows, row -> row.end().sourceUrl()))
                .param("runId", runId)
                .update();
    }

    private static String artist(MomentRow row, Function<Credit, String> field) {
        Credit credit = row.moment().credit();
        return credit == null ? null : field.apply(credit);
    }

    private static String day(MomentRow row) {
        MomentDate date = row.moment().date();
        return date == null || date.day() == null ? null : date.day().toString();
    }

    private static Integer year(MomentRow row) {
        MomentDate date = row.moment().date();
        return date == null ? null : date.year();
    }

    /** One column of the rows as an array. A missing value stays in it as null, so that the columns line up. */
    private static <T> String[] texts(List<T> rows, Function<T, String> column) {
        return rows.stream().map(column).toArray(String[]::new);
    }
}

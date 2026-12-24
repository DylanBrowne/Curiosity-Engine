package com.curiosityengine.pipeline.run;

/**
 * What a run did, recorded on success and on failure (counts so far). The same record serves the
 * {@code ingest}, {@code enrich-music}, {@code enrich-books}, {@code enrich},
 * {@code pick-stories} and {@code enrich-osm} jobs; a count a job does not produce stays 0.
 *
 * @param discovered     ingest: distinct QIDs found in the region. Enrich: Wikipedia title targets plus image
 *                       file targets (one per item). Enrich-osm: current places in the region. Enrich-music: distinct
 *                       MusicBrainz venue IDs of the region's current places. Enrich-books: towns and people to
 *                       find books for. Pick-stories: places with a sentence to pick from. Tells
 *                       "nothing changed" apart from "nothing found"
 * @param fetched        ingest: QIDs sent to the entity API because they were new or changed (0 on an unchanged
 *                       re-run). Enrich: titles sent for extracts because they were new or changed, plus every
 *                       distinct Commons file (always fetched). Enrich-osm: OpenStreetMap features in the
 *                       snapshot that match a place, changed or not. Enrich-music: MusicBrainz requests answered, one
 *                       per venue or release, including the answer that there is no such record. Enrich-books:
 *                       Open Library requests answered, one per distinct place subject or author ID. Pick-stories:
 *                       replies received from the picker in this run
 * @param rawInserted    new raw rows, all jobs (0 on a re-run with unchanged upstream data). Pick-stories: replies
 *                       stored
 * @param stagedUpserted ingest: staging rows that were new or actually changed. Other jobs: 0
 * @param rejected       ingest and enrich: rejections recorded in this run, including items still invalid from
 *                       earlier runs (re-derivation re-records persistent rejections every run; see
 *                       {@code ops.rejected_record}). Enrich-osm: links held back as doubtful. Enrich-music: artists
 *                       whose Wikidata item was rejected as a topic. Pick-stories: stored answers for the current
 *                       places that are no use, from this run or earlier ones
 * @param skipped        ingest: QIDs the source reported as missing or redirected. Enrich: distinct titles
 *                       missing from the Wikipedia revision check. Enrich-osm: OpenStreetMap IDs claimed by
 *                       Wikidata but not found in the snapshot, counted once per place. Enrich-music: venues and
 *                       releases that could not be fetched, whether or not an older raw row was used. Pick-stories:
 *                       places the picker gave no answer for
 * @param retired        ingest: places retired because they are no longer discovered. Other jobs: 0
 * @param topicsStaged   ingest: linked non-place items staged as topics. Enrich-music: artists staged as topics. Other
 *                       jobs: 0
 * @param enriched       staging rows written (new or actually changed). Enrich: summaries and images.
 *                       Enrich-osm: features and links. Enrich-music: moments and closing dates, deleted ones
 *                       included. Enrich-books: books and their links, deleted ones included. Pick-stories: the history
 *                       hooks staged, unchanged ones included. Ingest: 0
 */
public record RunCounts(
        int discovered,
        int fetched,
        int rawInserted,
        int stagedUpserted,
        int rejected,
        int skipped,
        int retired,
        int topicsStaged,
        int enriched) {

    public static final RunCounts ZERO = new RunCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);
}

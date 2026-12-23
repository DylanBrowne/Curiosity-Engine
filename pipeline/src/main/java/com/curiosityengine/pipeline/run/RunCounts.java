package com.curiosityengine.pipeline.run;

/**
 * What a run did, recorded on success and on failure (counts so far). The same record serves the
 * {@code ingest}, {@code enrich} and {@code enrich-osm} jobs; a count a job does not produce stays 0.
 *
 * @param discovered     ingest: distinct QIDs found in the region. Enrich: Wikipedia title targets plus image
 *                       file targets (one per item). Enrich-osm: current places in the region. Tells "nothing
 *                       changed" apart from "nothing found"
 * @param fetched        ingest: QIDs sent to the entity API because they were new or changed (0 on an unchanged
 *                       re-run). Enrich: titles sent for extracts because they were new or changed, plus every
 *                       distinct Commons file (always fetched). Enrich-osm: OpenStreetMap features in the
 *                       snapshot that match a place, changed or not
 * @param rawInserted    new raw rows, all jobs (0 on a re-run with unchanged upstream data)
 * @param stagedUpserted ingest: staging rows that were new or actually changed. Enrich and enrich-osm: 0
 * @param rejected       ingest and enrich: rejections recorded in this run, including items still invalid from
 *                       earlier runs (re-derivation re-records persistent rejections every run; see
 *                       {@code ops.rejected_record}). Enrich-osm: links held back as doubtful
 * @param skipped        ingest: QIDs the source reported as missing or redirected. Enrich: distinct titles
 *                       missing from the Wikipedia revision check. Enrich-osm: OpenStreetMap IDs claimed by
 *                       Wikidata but not found in the snapshot, counted once per place
 * @param retired        ingest: places retired because they are no longer discovered. Enrich and enrich-osm: 0
 * @param topicsStaged   ingest: linked non-place items staged as topics. Enrich and enrich-osm: 0
 * @param enriched       staging rows written (new or actually changed). Enrich: summaries and images.
 *                       Enrich-osm: features and links. Ingest: 0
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

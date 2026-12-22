package com.curiosityengine.pipeline.run;

/**
 * What a run did, recorded on success and on failure (counts so far). The same record serves the
 * {@code ingest} and {@code enrich} jobs; a count a job does not produce stays 0.
 *
 * @param discovered     ingest: distinct QIDs found in the region. Enrich: Wikipedia title targets plus image
 *                       file targets (one per item). Tells "nothing changed" apart from "nothing found"
 * @param fetched        ingest: QIDs sent to the entity API because they were new or changed. Enrich: titles
 *                       sent for extracts because they were new or changed, plus every distinct Commons file
 *                       (always fetched). Ingest: 0 on an unchanged re-run
 * @param rawInserted    new raw rows, both jobs (0 on a re-run with unchanged upstream data)
 * @param stagedUpserted ingest: staging rows that were new or actually changed. Enrich: 0
 * @param rejected       rejections recorded in this run, both jobs, including items still invalid from earlier
 *                       runs (re-derivation re-records persistent rejections every run; see
 *                       {@code ops.rejected_record})
 * @param skipped        ingest: QIDs the source reported as missing or redirected. Enrich: distinct titles
 *                       missing from the Wikipedia revision check
 * @param retired        ingest: places retired because they are no longer discovered. Enrich: 0
 * @param topicsStaged   ingest: linked non-place items staged as topics. Enrich: 0
 * @param enriched       enrich: summary and image staging rows written (new or actually changed). Ingest: 0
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

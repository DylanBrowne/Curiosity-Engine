package com.curiosityengine.pipeline.run;

/**
 * What a run did, recorded on success and on failure (counts so far).
 *
 * @param discovered     distinct QIDs found in the region; tells "nothing changed" apart from "nothing found"
 * @param fetched        QIDs sent to the entity API because they were new or changed (0 on an unchanged re-run)
 * @param rawInserted    new raw rows (0 on a re-run with unchanged upstream data)
 * @param stagedUpserted staging rows that were new or actually changed
 * @param rejected       rejections recorded in this run, including items still invalid from earlier runs
 *                       (re-derivation re-records persistent rejections every run; see {@code ops.rejected_record})
 * @param skipped        QIDs the source reported as missing or redirected
 * @param retired        places retired because they are no longer discovered
 * @param topicsStaged   linked non-place items staged as topics
 * @param enriched       enrichment staging rows (summaries and images) that were new or actually changed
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

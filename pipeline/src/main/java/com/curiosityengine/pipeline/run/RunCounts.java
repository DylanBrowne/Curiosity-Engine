package com.curiosityengine.pipeline.run;

/**
 * What a run did, recorded on success and on failure (counts so far).
 *
 * @param discovered     distinct QIDs found in the region; tells "nothing changed" apart from "nothing found"
 * @param rawInserted    new raw rows (0 on a re-run with unchanged upstream data)
 * @param stagedUpserted staging rows that were new or actually changed
 * @param rejected       entities that failed parsing rules (see {@code ops.rejected_record})
 * @param skipped        QIDs the source reported as missing or redirected
 */
public record RunCounts(int discovered, int rawInserted, int stagedUpserted, int rejected, int skipped) {

    public static final RunCounts ZERO = new RunCounts(0, 0, 0, 0, 0);
}

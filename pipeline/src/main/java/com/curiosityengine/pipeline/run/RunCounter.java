package com.curiosityengine.pipeline.run;

/**
 * The counts of a run while it is working, for the jobs that stage behind the drop guard. {@link RunCounts} says what
 * each count means for each job. A job leaves those it does not produce at 0.
 *
 * <p>A plain tally with open fields, used by one run on one thread. What leaves the job is a {@link #snapshot()}.
 */
public final class RunCounter {

    public int discovered;
    public int fetched;
    public int rawInserted;
    public int rejected;
    public int skipped;
    public int topicsStaged;
    public int enriched;

    /** The counts so far. The two that only {@code ingest} produces are 0. */
    public RunCounts snapshot() {
        return new RunCounts(discovered, fetched, rawInserted, 0, rejected, skipped, 0, topicsStaged, enriched);
    }
}

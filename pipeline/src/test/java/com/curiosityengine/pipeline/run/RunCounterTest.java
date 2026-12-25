package com.curiosityengine.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RunCounterTest {

    /** Nine numbers in a row: two that changed places would still compile, and quietly record wrong counts. */
    @Test
    void everyCountGetsItsOwnPlace() {
        RunCounter counter = new RunCounter();
        counter.discovered = 1;
        counter.fetched = 2;
        counter.rawInserted = 3;
        counter.rejected = 4;
        counter.skipped = 5;
        counter.topicsStaged = 6;
        counter.enriched = 7;

        RunCounts counts = counter.snapshot();

        assertThat(counts.discovered()).isEqualTo(1);
        assertThat(counts.fetched()).isEqualTo(2);
        assertThat(counts.rawInserted()).isEqualTo(3);
        assertThat(counts.rejected()).isEqualTo(4);
        assertThat(counts.skipped()).isEqualTo(5);
        assertThat(counts.topicsStaged()).isEqualTo(6);
        assertThat(counts.enriched()).isEqualTo(7);
        assertThat(counts.stagedUpserted()).as("only ingest").isZero();
        assertThat(counts.retired()).as("only ingest").isZero();
    }

    @Test
    void snapshotDoesNotChangeAfterwards() {
        RunCounter counter = new RunCounter();
        RunCounts before = counter.snapshot();

        counter.fetched++;

        assertThat(before).isEqualTo(RunCounts.ZERO);
    }
}

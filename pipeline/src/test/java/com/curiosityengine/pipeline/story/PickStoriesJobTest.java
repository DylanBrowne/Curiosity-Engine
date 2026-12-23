package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PickStoriesJobTest {

    @Test
    void pauseDoublesAfterEachAttempt() {
        assertThat(PickStoriesJob.pauseMs(1000, 1)).isEqualTo(2000);
        assertThat(PickStoriesJob.pauseMs(1000, 2)).isEqualTo(4000);
        assertThat(PickStoriesJob.pauseMs(1000, 3)).isEqualTo(8000);
        assertThat(PickStoriesJob.pauseMs(0, 3)).isZero();
    }

    @Test
    void pauseIsNeverLongerThanAMinute() {
        assertThat(PickStoriesJob.pauseMs(1000, 5)).isEqualTo(32_000);
        assertThat(PickStoriesJob.pauseMs(1000, 6)).isEqualTo(60_000);
        assertThat(PickStoriesJob.pauseMs(1000, 1000)).isEqualTo(60_000);
        assertThat(PickStoriesJob.pauseMs(Long.MAX_VALUE, 1)).isEqualTo(60_000);
    }
}

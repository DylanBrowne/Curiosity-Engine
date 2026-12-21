package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QualityChecksTest {

    @Test
    void dropPassesOnFirstBuild() {
        QualityCheckResult result = QualityChecks.placeCountDrop(0, 0, false);

        assertThat(result.passed()).isTrue();
        assertThat(result.name()).isEqualTo("place_count_drop");
        assertThat(result.severity()).isEqualTo(Severity.BLOCKING);
    }

    @Test
    void dropAtExactly80PercentPasses() {
        assertThat(QualityChecks.placeCountDrop(1000, 800, false).passed()).isTrue();
    }

    @Test
    void dropBelow80PercentFails() {
        QualityCheckResult result = QualityChecks.placeCountDrop(1000, 799, false);

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).contains("baseline=1000", "current=799", "min=800", "acceptDrop=false");
    }

    @Test
    void acceptDropOverrides() {
        assertThat(QualityChecks.placeCountDrop(1000, 100, true).passed()).isTrue();
    }

    @Test
    void unresolvedRatioBoundaries() {
        assertThat(QualityChecks.unresolvedLinkRatio(10, 100).passed()).isTrue();
        assertThat(QualityChecks.unresolvedLinkRatio(11, 100).passed()).isFalse();
        assertThat(QualityChecks.unresolvedLinkRatio(0, 0).passed()).isTrue();
        assertThat(QualityChecks.unresolvedLinkRatio(11, 100).severity()).isEqualTo(Severity.BLOCKING);
    }
}

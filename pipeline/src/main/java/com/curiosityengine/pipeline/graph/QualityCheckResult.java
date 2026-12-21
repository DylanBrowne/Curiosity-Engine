package com.curiosityengine.pipeline.graph;

/**
 * The outcome of one quality check on a freshly built graph.
 *
 * @param name     stable check name, the key in {@code ops.quality_check_result}
 * @param severity whether a failure blocks promotion
 * @param passed   whether the rule held
 * @param detail   human-readable numbers and thresholds behind the verdict
 */
public record QualityCheckResult(String name, Severity severity, boolean passed, String detail) {}

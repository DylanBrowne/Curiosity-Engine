package com.curiosityengine.pipeline.graph;

/** How much a failed quality check matters: only {@code BLOCKING} stops a graph from being promoted. */
public enum Severity {
    BLOCKING,
    WARNING,
    INFO
}

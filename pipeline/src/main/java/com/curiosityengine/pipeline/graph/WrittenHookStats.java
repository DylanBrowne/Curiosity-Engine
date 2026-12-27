package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.WrittenHookCheck.Problem;
import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What one graph build did with the written hooks.
 *
 * @param published   places whose main hook is a written one
 * @param leftOut     places whose written hook no longer fits their summary, sorted, under the first problem found. Every
 *                    problem has an entry, also an empty one.
 * @param withoutLine places that somebody has to read: they have a summary but no hook and no line in the file, sorted.
 *                    Without a music moment they are not suggested until then.
 */
record WrittenHookStats(int published, SortedMap<Problem, List<String>> leftOut, List<String> withoutLine) {

    WrittenHookStats {
        SortedMap<Problem, List<String>> all = new TreeMap<>();
        for (Problem problem : Problem.values()) {
            all.put(problem, leftOut.getOrDefault(problem, List.of()).stream().sorted().toList());
        }
        leftOut = Collections.unmodifiableSortedMap(all);
        withoutLine = withoutLine.stream().sorted().toList();
    }
}

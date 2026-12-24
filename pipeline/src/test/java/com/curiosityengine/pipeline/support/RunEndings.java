package com.curiosityengine.pipeline.support;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.test.system.CapturedOutput;

/** What a job logged about how its runs ended. */
public final class RunEndings {

    private RunEndings() {}

    /** The level and message of each line in which this job's own logger says how a run ended, in order. */
    public static List<String> of(Class<?> job, CapturedOutput output) {
        Pattern ending = Pattern.compile(
                "(?m)^\\S+ +(\\w+) .*\\." + job.getSimpleName() + " +: (Run \\d+ (?:succeeded|stopped|failed).*?)\\r?$");
        return ending.matcher(output.getOut()).results()
                .map(line -> line.group(1) + " " + line.group(2)).toList();
    }
}

package com.curiosityengine.pipeline.graph;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * The hooks written by AI from the Wikipedia summaries, one line for each place somebody has read (ADR 0011). The file is
 * read once, at the start. A mistake in its form stops the program: skipping a line quietly would hide it.
 */
@Component
class WrittenHookFile {

    private static final String SETTING = "curiosity.graph.written-hooks";
    private static final String HEADER = "qid\tplace\trevision_id\thook\tbased_on\tno_hook_because\twritten_by";
    private static final int COLUMNS = 7;
    private static final int LONGEST_HOOK = 160; // docs/m4/hook-rule.md
    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");
    private static final Pattern REVISION = Pattern.compile("[1-9][0-9]*");

    private final Map<String, WrittenHook> lines;

    WrittenHookFile(GraphProperties props) {
        this.lines = parse(read(props.writtenHooks()));
    }

    /** The line of a place, or empty if nobody has read its summary yet. The line may say that there is no hook. */
    Optional<WrittenHook> line(String qid) {
        return Optional.ofNullable(lines.get(qid));
    }

    int size() {
        return lines.size();
    }

    private static List<String> read(Resource file) {
        if (file == null) {
            throw new IllegalStateException(SETTING + " is not set");
        }
        // A new decoder reports bytes that are not UTF-8 instead of replacing them.
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8.newDecoder()))) {
            return new ArrayList<>(reader.lines().toList());
        } catch (IOException | UncheckedIOException e) {
            throw new IllegalStateException(SETTING + ": cannot read " + file.getDescription(), e);
        }
    }

    private static Map<String, WrittenHook> parse(List<String> lines) {
        while (!lines.isEmpty() && lines.getLast().isBlank()) {
            lines.removeLast();
        }
        if (lines.isEmpty() || !lines.getFirst().equals(HEADER)) {
            throw badLine(1, "the header must be the seven column names, separated by tabs");
        }
        Map<String, WrittenHook> hooks = new HashMap<>();
        Map<String, Integer> lineNumbers = new HashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            int number = i + 1;
            WrittenHook hook = hook(number, lines.get(i).split("\t", -1));
            Integer earlier = lineNumbers.put(hook.qid(), number);
            if (earlier != null) {
                throw badLine(number, "the same place as line " + earlier);
            }
            hooks.put(hook.qid(), hook);
        }
        return Map.copyOf(hooks);
    }

    private static WrittenHook hook(int number, String[] fields) {
        if (fields.length != COLUMNS) {
            throw badLine(number, "not seven fields separated by tabs");
        }
        String qid = fields[0];
        String text = fields[3];
        String basedOn = fields[4];
        String noHookBecause = fields[5];
        if (!QID.matcher(qid).matches()) {
            throw badLine(number, "not a Wikidata QID");
        }
        if (!REVISION.matcher(fields[2]).matches()) {
            throw badLine(number, "not the number of a Wikipedia revision");
        }
        if (text.isBlank() == noHookBecause.isBlank()) {
            throw badLine(number, "either a hook or a reason why there is none");
        }
        if (text.isBlank() != basedOn.isBlank()) {
            throw badLine(number, "a hook needs the words it is based on, and only a hook has them");
        }
        if (text.length() > LONGEST_HOOK) {
            throw badLine(number, text.length() + " characters, and a hook has at most " + LONGEST_HOOK);
        }
        if (fields[6].isBlank()) {
            throw badLine(number, "it does not say who wrote it");
        }
        return new WrittenHook(qid, text.strip(), basedOn);
    }

    private static IllegalStateException badLine(int number, String wrong) {
        return new IllegalStateException(SETTING + ", line " + number + ": " + wrong);
    }
}

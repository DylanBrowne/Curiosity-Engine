package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.SuggestionRules.Review;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * The hooks written by AI from Wikipedia, one line for each place somebody has read (ADR 0011). The file is
 * read once, at the start. A mistake in its form stops the program: skipping a line quietly would hide it.
 */
@Component
class WrittenHookFile {

    private static final String SETTING = "curiosity.graph.written-hooks";
    private static final String HEADER = "qid\tplace\trevision_id\thook\tbased_on\tno_hook_because\tsuggest\tlook_again\twritten_by";
    private static final int COLUMNS = 9;
    private static final int LONGEST_HOOK = 160; // docs/m4/hook-rule.md
    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");
    private static final Pattern REVISION = Pattern.compile("[1-9][0-9]*");

    /** The answers of the column {@code suggest}. */
    private static final Map<String, Review> ANSWERS = Map.of("yes", Review.SUGGEST, "unknown", Review.UNKNOWN,
            "closed for now", Review.CLOSED_FOR_NOW, "no", Review.DO_NOT_SUGGEST);

    private final Map<String, WrittenHook> lines;

    WrittenHookFile(GraphProperties props) {
        this.lines = parse(read(props.writtenHooks()));
    }

    /** The line of a place, or empty if nobody has read about it yet. It may say that there is no hook. */
    Optional<WrittenHook> line(String qid) {
        return Optional.ofNullable(lines.get(qid));
    }

    /** What somebody who read about the place decided, or {@link Review#NOT_READ}. */
    Review review(String qid) {
        return line(qid).map(WrittenHook::review).orElse(Review.NOT_READ);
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
            throw badLine(1, "the header must be the nine column names, separated by tabs");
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
            throw badLine(number, "not nine fields separated by tabs");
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
        Review review = ANSWERS.get(fields[6]);
        if (review == null) {
            throw badLine(number, "suggest must be yes, unknown, closed for now or no");
        }
        if (!text.isBlank() && review != Review.SUGGEST && review != Review.CLOSED_FOR_NOW) {
            throw badLine(number, "a place with a hook must be suggested, or closed for now");
        }
        LocalDate lookAgain = lookAgain(number, review, fields[7]);
        if (fields[8].isBlank()) {
            throw badLine(number, "it does not say who wrote it");
        }
        return new WrittenHook(qid, text.strip(), basedOn, review, lookAgain);
    }

    private static LocalDate lookAgain(int number, Review review, String date) {
        if (review != Review.CLOSED_FOR_NOW) {
            if (!date.isEmpty()) {
                throw badLine(number, "only a place that is closed for now has a date");
            }
            return null;
        }
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw badLine(number, "a place that is closed for now needs a date in look_again, like 2027-06-30");
        }
    }

    private static IllegalStateException badLine(int number, String wrong) {
        return new IllegalStateException(SETTING + ", line " + number + ": " + wrong);
    }
}

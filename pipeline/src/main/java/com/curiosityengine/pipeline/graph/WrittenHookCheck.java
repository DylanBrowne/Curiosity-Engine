package com.curiosityengine.pipeline.graph;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether a written hook still fits the summary it was written from (ADR 0011). It compares single words and digits, not
 * the sense, so it lets through:
 * <ul>
 *   <li>a true number or name in a wrong claim
 *   <li>a number in words ("two islands"), which is usually an honest count
 *   <li>a new name made of words that are in the summary ("Mount Tacoma" from Mount Rainier and Tacoma)
 *   <li>a name at the start of a sentence, or after a colon or an abbreviation with a period, where any word may have a
 *       capital letter
 * </ul>
 * Those are for whoever reads the hooks before they go into the file.
 */
final class WrittenHookCheck {

    enum Problem {
        /** The words it rests on are not in the summary any more. */
        QUOTE,
        /** It has a number in digits that is not in the summary or the place's name. */
        NUMBER,
        /** It has a word with a capital letter that is not in the summary or the place's name. */
        NAME
    }

    /** Between two passages of {@link WrittenHook#basedOn}. */
    private static final Pattern GAP = Pattern.compile(Pattern.quote(" [...] "));
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Pattern WORD = Pattern.compile("\\p{L}[\\p{L}\\p{M}']*");
    /** The text before a word, if a sentence starts with it. */
    private static final Pattern SENTENCE_STARTS = Pattern.compile("(?:^|[.?!:][\"')]*\\s+)[\"'(]*$");
    /** Also the spaces that do not break a line, and a line break itself. */
    private static final Pattern WHITE_SPACE = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern POSSESSIVE = Pattern.compile("'s?$");

    private WrittenHookCheck() {}

    /** The first problem, or empty if the hook may be published. */
    static Optional<Problem> problem(WrittenHook hook, String label, String summary) {
        String text = plain(hook.text());
        String source = plain(summary);
        String known = plain(label) + "\n" + source;
        if (!Arrays.stream(GAP.split(plain(hook.basedOn()), -1)).map(String::strip)
                .allMatch(passage -> !passage.isEmpty() && source.contains(passage))) {
            return Optional.of(Problem.QUOTE);
        }
        if (!numbers(known).containsAll(numbers(text))) {
            return Optional.of(Problem.NUMBER);
        }
        return words(known).containsAll(names(text)) ? Optional.empty() : Optional.of(Problem.NAME);
    }

    /** Wikipedia writes quotation marks, dashes and spaces in several ways, and they all mean the same here. */
    private static String plain(String text) {
        String characters = text.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
                .replace('–', '-').replace('—', '-');
        return WHITE_SPACE.matcher(characters).replaceAll(" ");
    }

    private static Set<String> numbers(String text) {
        Set<String> numbers = new HashSet<>();
        for (Matcher number = NUMBER.matcher(text); number.find(); ) {
            numbers.add(number.group());
        }
        return numbers;
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        for (Matcher word = WORD.matcher(text); word.find(); ) {
            words.add(withoutPossessive(word.group()));
        }
        return words;
    }

    /** The words with a capital letter, except the first of each sentence. */
    private static Set<String> names(String text) {
        Set<String> names = new HashSet<>();
        for (Matcher word = WORD.matcher(text); word.find(); ) {
            if (Character.isUpperCase(word.group().codePointAt(0))
                    && !SENTENCE_STARTS.matcher(text.substring(0, word.start())).find()) {
                names.add(withoutPossessive(word.group()));
            }
        }
        return names;
    }

    private static String withoutPossessive(String word) {
        return POSSESSIVE.matcher(word).replaceFirst("");
    }
}

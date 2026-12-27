package com.curiosityengine.pipeline.graph;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether a written hook still fits the Wikipedia article it was written from (ADR 0011). The words it rests on may stand
 * anywhere in the article (ADR 0013). Its numbers and names must be in those words, the introduction or the place's name: in
 * the rest of a long article almost any of them can be found somewhere, which proves nothing.
 *
 * <p>It compares single words and digits, not the sense, so it lets through:
 * <ul>
 *   <li>a true number or name in a wrong claim
 *   <li>a number in words ("two islands"), which is usually an honest count
 *   <li>a new name made of words that are in those texts ("Mount Tacoma" from Mount Rainier and Tacoma)
 *   <li>a name at the start of a sentence, or after a colon or an abbreviation with a period, where any word may have a
 *       capital letter
 * </ul>
 * Those are for whoever reads the hooks before they go into the file.
 */
final class WrittenHookCheck {

    enum Problem {
        /** The words it rests on are not in the article any more, or the article is not stored. */
        QUOTE,
        /** It has a number in digits that is not in the words it rests on, the introduction or the place's name. */
        NUMBER,
        /** The same for a word with a capital letter. */
        NAME
    }

    /** Between two passages of {@link WrittenHook#basedOn}. */
    private static final Pattern GAP = Pattern.compile(Pattern.quote(" [...] "));
    /**
     * A place in a text that is not in the middle of a word or a number, not even at the comma of 1,200 or the apostrophe
     * of O'Dea. Only a possessive may be left off.
     */
    private static final String NOT_INSIDE = "(?!(?<=[\\p{L}\\p{N}])[\\p{L}\\p{N}]|(?<=\\d[.,])\\d|(?<=\\d)[.,]\\d"
            + "|(?<=\\p{L}')\\p{L}|(?<=\\p{L})'(?!s\\b)\\p{L})";
    /** Fewer words than this are in almost any long article, so they would prove whatever number or name they are. */
    private static final int MIN_WORDS = 3;
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Pattern WORD = Pattern.compile("\\p{L}[\\p{L}\\p{M}']*");
    /** The text before a word, if a sentence starts with it. */
    private static final Pattern SENTENCE_STARTS = Pattern.compile("(?:^|[.?!:][\"')]*\\s+)[\"'(]*$");
    /** Also the spaces that do not break a line, and a line break itself. */
    private static final Pattern WHITE_SPACE = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern POSSESSIVE = Pattern.compile("'s?$");

    private WrittenHookCheck() {}

    /**
     * The first problem, or empty if the hook may be published.
     *
     * @param article the full article, or null if none is stored
     */
    static Optional<Problem> problem(WrittenHook hook, String label, String introduction, String article) {
        String text = plain(hook.text());
        boolean quoted = article == null
                ? restsOn(hook.basedOn(), introduction) : restsOn(hook.basedOn(), introduction, article);
        if (!quoted) {
            return Optional.of(Problem.QUOTE);
        }
        String known = String.join("\n", plain(label), plain(introduction), plain(hook.basedOn()));
        if (!numbers(known).containsAll(numbers(text))) {
            return Optional.of(Problem.NUMBER);
        }
        return words(known).containsAll(names(text)) ? Optional.empty() : Optional.of(Problem.NAME);
    }

    /**
     * Whether every passage of {@link WrittenHook#basedOn} has at least three words and is in one of the texts, word for
     * word and in whole words.
     */
    static boolean restsOn(String basedOn, String... texts) {
        List<String> sources = Arrays.stream(texts).map(WrittenHookCheck::plain).toList();
        return Arrays.stream(GAP.split(plain(basedOn), -1)).map(String::strip)
                .allMatch(passage -> isLongEnough(passage) && sources.stream().anyMatch(wholeWords(passage)));
    }

    private static boolean isLongEnough(String passage) {
        return Arrays.stream(passage.split(" ")).filter(LETTER_OR_DIGIT.asPredicate()).count() >= MIN_WORDS;
    }

    private static Predicate<String> wholeWords(String passage) {
        return Pattern.compile(NOT_INSIDE + Pattern.quote(passage) + NOT_INSIDE).asPredicate();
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

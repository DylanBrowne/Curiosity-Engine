package com.curiosityengine.pipeline.story;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits the plain text of a Wikipedia summary into sentences. One of them may be shown to people on its own, so a
 * broken sentence is worse than two joined ones or a lost one: where it is unclear, the text is not split.
 *
 * <p>Only text that ends in closing punctuation is a sentence. A line without it at the end is a heading, a list item
 * or a sentence cut in half by the line break. It is left out, and so is the first piece of the next line, which may
 * be the other half.
 *
 * <p>Double quotes are paired without nesting: a quotation that has straight quotes inside it is not recognised whole,
 * and can be split.
 */
final class SentenceSplitter {

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    /**
     * The punctuation that can end a sentence, with the quotes and brackets that close with it, if what follows can
     * start one: a capital letter, a digit, or an opening quote or bracket. Straight quotes can be either.
     */
    private static final Pattern END = Pattern.compile(
            "[.!?…]+[\"'”’)\\]]*(?=[\\s\\p{Zs}]+[\\p{Lu}\\p{Lt}\\p{Nd}\"'“‘(\\[])");

    /** Ends in closing punctuation. A colon, a semicolon or a comma does not close a sentence. */
    private static final Pattern FINISHED = Pattern.compile("[.!?…][\"'”’)\\]]*$");

    /** A lone capital, as in "J. D. Howard", or letters with periods between them, as in "U.S" and "A.M.A". */
    private static final Pattern INITIALS = Pattern.compile("\\p{Lu}|(\\p{L}{1,2}\\.)+\\p{L}{1,2}");

    /** Abbreviations that a name or a number follows, so that no sentence ends in one. */
    private static final Set<String> NEVER_LAST = Set.of(
            "Mr", "Mrs", "Ms", "Dr", "Prof", "Rev", "Msgr", "Gov", "Sen", "Rep",
            "Fr", "Hon", "Pres", "Supt", "Gen", "Col", "Maj", "Capt", "Cmdr", "Lt", "Sgt", "Cpl", "Pvt", "Adm", "Brig",
            "Mt", "v", "vs");

    /** Other abbreviations, which can also be the last word of their sentence. */
    private static final Set<String> ABBREVIATIONS = Set.of(
            "St", "Ste", "Ft", "Pt", "Pl", "Rt", "Ave", "Blvd", "Rd", "Hwy", "Pkwy",
            "Jan", "Feb", "Mar", "Apr", "Aug", "Sep", "Sept", "Oct", "Nov", "Dec",
            "Jr", "Sr", "Inc", "Co", "Corp", "Ltd", "Bros", "Univ", "Dept", "No", "Nos", "Vol", "Sec",
            "in", "oz", "b", "c", "ca", "etc", "est", "approx", "lit");

    /**
     * Words that a sentence often starts with, and that rarely follow an abbreviation inside one. "A" is not among
     * them, because it is also an initial.
     */
    private static final Set<String> SENTENCE_STARTERS = Set.of(
            "The", "It", "Its", "In", "He", "She", "They", "His", "Her", "Their", "This", "These", "There",
            "On", "At", "After", "Before", "During", "Today", "Since", "As", "An", "However", "When", "While",
            "Following", "Located", "Originally", "Although", "Now", "Also");

    private SentenceSplitter() {}

    /**
     * The sentences in order. Each is an exact part of the text, without the space around it, and ends in closing
     * punctuation.
     */
    static List<String> split(String text) {
        List<String> sentences = new ArrayList<>();
        boolean cut = false; // whether the last line that was not blank ended without closing punctuation
        for (String line : LINE_BREAK.split(text)) {
            List<String> pieces = pieces(line);
            if (pieces.isEmpty()) {
                continue;
            }
            boolean unfinished = !FINISHED.matcher(pieces.getLast()).find();
            int from = cut ? 1 : 0;
            int to = unfinished ? pieces.size() - 1 : pieces.size();
            if (from < to) {
                sentences.addAll(pieces.subList(from, to));
            }
            cut = unfinished;
        }
        return sentences;
    }

    /** The line cut after each end of a sentence. The last piece may have none. */
    private static List<String> pieces(String line) {
        List<String> pieces = new ArrayList<>();
        BitSet quoted = quoted(line);
        Matcher end = END.matcher(line);
        int start = 0;
        while (end.find()) {
            if (!quoted.get(end.end()) && !goesOn(line, end)) {
                add(pieces, line.substring(start, end.end()));
                start = end.end();
            }
        }
        add(pieces, line.substring(start));
        return pieces;
    }

    /**
     * The positions inside a quotation in double quotes: after its opening mark, up to and including its closing one.
     * A mark without a partner counts for nothing. A straight quote opens if it follows a space, a bracket or a dash.
     */
    private static BitSet quoted(String line) {
        BitSet quoted = new BitSet();
        int straight = -1;
        int curly = -1;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '“') {
                curly = i;
            } else if (c == '”' && curly >= 0) {
                quoted.set(curly + 1, i + 1);
                curly = -1;
            } else if (c == '"') {
                if (i == 0 || isSpace(line.charAt(i - 1)) || "([—–-".indexOf(line.charAt(i - 1)) >= 0) {
                    straight = i;
                } else if (straight >= 0) {
                    quoted.set(straight + 1, i + 1);
                    straight = -1;
                }
            }
        }
        return quoted;
    }

    /** Whether the sentence goes on after the punctuation found. */
    private static boolean goesOn(String line, Matcher end) {
        String found = end.group();
        boolean ellipsis = found.startsWith("…") || found.startsWith("..");
        // As in "Wait Wait... Don't Tell Me". One that closes a quotation is left to end its sentence.
        if (ellipsis && found.chars().noneMatch(c -> "\"'”’".indexOf(c) >= 0)) {
            return !startsSentence(line, end.end());
        }
        String word = wordBefore(line, end.start());
        // A capital before "!" can be part of a name, as in "Impulse! Records".
        if (found.startsWith("!") && !word.isEmpty() && Character.isUpperCase(word.charAt(0))) {
            return !startsSentence(line, end.end());
        }
        if (ellipsis || !found.startsWith(".")) {
            return false;
        }
        if (NEVER_LAST.contains(word)) {
            return true;
        }
        // Other abbreviations can also be the last word of their sentence.
        return (ABBREVIATIONS.contains(word) || INITIALS.matcher(word).matches()) && !startsSentence(line, end.end());
    }

    /** The letters and periods that end just before {@code index}. */
    private static String wordBefore(String line, int index) {
        int from = index;
        while (from > 0 && isWordPart(line.charAt(from - 1))) {
            from--;
        }
        return line.substring(from, index);
    }

    private static boolean startsSentence(String line, int index) {
        return SENTENCE_STARTERS.contains(wordAt(line, index));
    }

    /** The word after the space that starts at {@code index}. */
    private static String wordAt(String line, int index) {
        int from = index;
        while (from < line.length() && isSpace(line.charAt(from))) {
            from++;
        }
        int to = from;
        while (to < line.length() && Character.isLetter(line.charAt(to))) {
            to++;
        }
        return line.substring(from, to);
    }

    private static boolean isWordPart(char c) {
        return Character.isLetter(c) || c == '.';
    }

    /** Also the no-break space, which {@link String#strip} keeps. */
    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private static void add(List<String> pieces, String part) {
        int from = 0;
        int to = part.length();
        while (from < to && isSpace(part.charAt(from))) {
            from++;
        }
        while (to > from && isSpace(part.charAt(to - 1))) {
            to--;
        }
        if (from < to) {
            pieces.add(part.substring(from, to));
        }
    }
}

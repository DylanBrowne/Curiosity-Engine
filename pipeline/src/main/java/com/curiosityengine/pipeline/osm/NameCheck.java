package com.curiosityengine.pipeline.osm;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Whether two names mean the same place. A linked feature can be a neighbour or a successor business, and showing its
 * address would be worse than showing none, so in doubt the names do not fit.
 *
 * <p>The steps were measured as they are on pairs of live names. A change to one of them needs a new measurement.
 */
@Component
class NameCheck {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** Deleted and not split at, so that "Mark's" is one word with "Marks". */
    private static final Pattern DELETED = Pattern.compile("[’'`.]");
    private static final Pattern BETWEEN_WORDS = Pattern.compile("[^a-z0-9]+");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    /** Part of the rule, not settings: two spellings of one word. */
    private static final Map<String, String> SPELLINGS =
            Map.of("saint", "st", "mount", "mt", "theatre", "theater", "centre", "center");
    /** Words that one source writes and another leaves out. */
    private static final Set<String> SMALL_WORDS = Set.of(
            "the", "and", "for", "of", "at", "in", "on", "a", "an", "no", "by", "to", "de", "la", "llc", "inc");

    private final Set<String> genericWords;

    NameCheck(OsmProperties props) {
        this.genericWords = props.genericNameWords();
    }

    /** True if any of our names and any of theirs mean the same place. */
    boolean fits(Collection<String> ours, Collection<String> theirs, Set<String> regionWords) {
        List<List<String>> others = theirs.stream().map(NameCheck::words).toList();
        return ours.stream().map(NameCheck::words)
                .anyMatch(our -> others.stream().anyMatch(their -> pairFits(our, their, regionWords)));
    }

    private boolean pairFits(List<String> ours, List<String> theirs, Set<String> regionWords) {
        // Without this, two names in another script would both be empty and so equal.
        if (ours.isEmpty() || theirs.isEmpty()) {
            return false;
        }
        // Compared without spaces, so that "Green Lake" fits "Greenlake". Equal words are equal this way too.
        if (String.join("", ours).equals(String.join("", theirs))) {
            return true;
        }
        Set<String> ourTelling = telling(ours, regionWords);
        Set<String> theirTelling = telling(theirs, regionWords);
        return !ourTelling.isEmpty() && !theirTelling.isEmpty()
                && (ourTelling.containsAll(theirTelling) || theirTelling.containsAll(ourTelling));
    }

    /** The words that say which place is meant, unlike "park" or the name of the city it is in. */
    private Set<String> telling(List<String> words, Set<String> regionWords) {
        return words.stream()
                .filter(word -> !genericWords.contains(word) && !regionWords.contains(word))
                .filter(word -> word.length() >= 3 || NUMBER.matcher(word).matches())
                .collect(Collectors.toSet());
    }

    private static List<String> words(String name) {
        String plain = Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD);
        plain = DELETED.matcher(MARKS.matcher(plain).replaceAll("")).replaceAll("");
        return Arrays.stream(BETWEEN_WORDS.split(plain))
                .filter(word -> !word.isEmpty())
                .map(word -> SPELLINGS.getOrDefault(word, word))
                .filter(word -> !SMALL_WORDS.contains(word))
                .toList();
    }
}

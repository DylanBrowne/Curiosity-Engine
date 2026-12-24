package com.curiosityengine.pipeline.books;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Picks the few books shown on the page of a town or of a person. */
@Component
class BookSelector {

    private static final int MAX_FOR_TOWN = 5;
    private static final int MAX_FOR_PERSON = 3;

    private static final Pattern PUBLIC_BODY_WORD = Pattern.compile(
            "\\b(dept|department|commission|council|committee|board|bureau|office)\\b");

    private static final Comparator<Book> MOST_EDITIONS_FIRST =
            Comparator.comparingInt(Book::editions).reversed().thenComparing(Book::workKey);

    /**
     * Government documents are left out: subjects are full of them, and some have more editions than any
     * book about the town.
     *
     * @param suffix the region's place suffix, such as {@code (wash.)}, which marks a town or its government
     *               when it is part of an author's name
     * @return at most {@value #MAX_FOR_TOWN}, the most printed first
     */
    List<Book> forTown(List<Book> books, String suffix) {
        List<Book> ordinary = books.stream()
                .filter(book -> !book.title().startsWith("["))
                .filter(book -> !book.authors().stream().allMatch(author -> isPublicBody(author, suffix)))
                .toList();
        return mostPrinted(ordinary, MAX_FOR_TOWN);
    }

    /** @return at most {@value #MAX_FOR_PERSON}, the most printed first */
    List<Book> forPerson(List<Book> books) {
        return mostPrinted(books, MAX_FOR_PERSON);
    }

    private static boolean isPublicBody(String author, String suffix) {
        String name = author.toLowerCase(Locale.ROOT);
        return name.startsWith("united states")
                || name.contains("(state)")
                || name.contains(suffix.toLowerCase(Locale.ROOT))
                || PUBLIC_BODY_WORD.matcher(name).find();
    }

    /** A work can come in twice, because the lists of a person with several author IDs are combined. */
    private static List<Book> mostPrinted(List<Book> books, int limit) {
        Set<String> seen = new HashSet<>();
        return books.stream()
                .sorted(MOST_EDITIONS_FIRST)
                .filter(book -> seen.add(book.workKey()))
                .limit(limit)
                .toList();
    }
}

package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BookSelectorTest {

    private static final String SUFFIX = "(wash.)";

    private final BookSelector selector = new BookSelector();

    @Test
    void governmentWorksAreDroppedForTowns() {
        List<Book> government = List.of(
                book("OL1W", 110, "[Relief of C. J. Baronett.]", "A. Writer"),
                book("OL2W", 1, "Report", "Tacoma (Wash.)"),
                book("OL3W", 1, "Report", "United States. Bureau of the Census"),
                book("OL4W", 1, "Report", "Washington (State)"),
                book("OL5W", 1, "Report", "Invented Dept."),
                book("OL6W", 1, "Report", "Invented Department of Parks"),
                book("OL7W", 1, "Report", "Invented Commission"),
                book("OL8W", 1, "Report", "Invented Council"),
                book("OL9W", 1, "Report", "Invented Committee"),
                book("OL10W", 1, "Report", "Invented Board"),
                book("OL11W", 1, "Report", "Invented Bureau"),
                book("OL12W", 1, "Report", "Invented Office"),
                book("OL13W", 1, "Report", "United States", "Tacoma (Wash.)"));

        assertThat(selector.forTown(government, SUFFIX)).isEmpty();
    }

    @Test
    void publicBodyWordsMatchOnlyWholeWords() {
        List<Book> books = List.of(
                book("OL1W", 2, "A life", "Ann Boardman"),
                book("OL2W", 1, "A guide", "Sam Officer"));

        assertThat(selector.forTown(books, SUFFIX)).isEqualTo(books);
    }

    @Test
    void mixedAuthorsAreKept() {
        Book mixed = book("OL1W", 1, "A history", "Tacoma (Wash.)", "A. Writer");

        assertThat(selector.forTown(List.of(mixed), SUFFIX)).containsExactly(mixed);
    }

    @Test
    void townRulesDoNotApplyToPeople() {
        Book report = book("OL1W", 1, "[A speech]", "United States. Congress");

        assertThat(selector.forPerson(List.of(report))).containsExactly(report);
    }

    @Test
    void mostEditionsFirstThenKey() {
        Book few = book("OL1W", 1, "Few", "A. Writer");
        Book manyLaterKey = book("OL9W", 5, "Many", "A. Writer");
        Book manyEarlierKey = book("OL10W", 5, "Many too", "A. Writer"); // keys compare as text
        List<Book> books = List.of(few, manyLaterKey, manyEarlierKey);

        assertThat(selector.forTown(books, SUFFIX)).containsExactly(manyEarlierKey, manyLaterKey, few);
        assertThat(selector.forPerson(books)).containsExactly(manyEarlierKey, manyLaterKey, few);
    }

    @Test
    void sameWorkIsListedOnce() {
        Book work = book("OL1W", 2, "Twice", "A. Writer");
        Book other = book("OL2W", 1, "Once", "A. Writer");

        assertThat(selector.forTown(List.of(work, other, work), SUFFIX)).containsExactly(work, other);
        assertThat(selector.forPerson(List.of(work, other, work))).containsExactly(work, other);
    }

    @Test
    void limitsAreFiveAndThree() {
        List<Book> books = IntStream.rangeClosed(1, 7)
                .mapToObj(i -> book("OL" + i + "W", 10 - i, "Book " + i, "A. Writer"))
                .toList();

        // What is left out must not take up one of the places.
        List<Book> town = new ArrayList<>(books);
        town.add(book("OL8W", 100, "[Relief of a claimant.]", "A. Writer"));
        List<Book> person = new ArrayList<>(books);
        person.add(books.getFirst());

        assertThat(selector.forTown(town, SUFFIX)).isEqualTo(books.subList(0, 5));
        assertThat(selector.forPerson(person)).isEqualTo(books.subList(0, 3));
    }

    private static Book book(String workKey, int editions, String title, String... authors) {
        return new Book(workKey, title, List.of(authors), null, editions);
    }
}

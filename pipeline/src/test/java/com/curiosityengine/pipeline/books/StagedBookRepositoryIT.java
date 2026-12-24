package com.curiosityengine.pipeline.books;

import static com.curiosityengine.pipeline.books.BookTarget.ABOUT_PLACE;
import static com.curiosityengine.pipeline.books.BookTarget.WRITTEN_BY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedBookRepositoryIT extends PostgresTestBase {

    private static final String REGION = "book-test";
    private static final String OTHER_REGION = "book-test-other";

    @Autowired StagedBookRepository repo;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long run1;
    private long run2;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        run1 = runs.start("enrich-books", REGION);
        run2 = runs.start("enrich-books", REGION);
    }

    // --- targets ---------------------------------------------------------------------------------

    @Test
    void townAndPersonTargets() {
        town("Q3", REGION);
        town("Q1", REGION);
        staging.placeExternalId("Q1", "P3847", "place:b");
        staging.placeExternalId("Q1", "P3847", "place:a");
        place("Q2", REGION); // no area ID, so no town
        staging.placeExternalId("Q2", "P3847", "place:c");
        town("Q4", REGION);
        staging.retire("Q4");
        town("Q5", OTHER_REGION);
        person("Q12", "Q2", "OL2A", "OL1A");
        person("Q11", "Q1", "OL3A");
        person("Q13", "Q5", "OL4A"); // linked from the other region only
        person("Q14", "Q4", "OL5A"); // linked from a retired place only

        assertThat(repo.targets(REGION)).containsExactly(
                new BookTarget("Q1", ABOUT_PLACE, "Label Q1", List.of("place:a", "place:b")),
                new BookTarget("Q11", WRITTEN_BY, "Topic Q11", List.of("OL3A")),
                new BookTarget("Q12", WRITTEN_BY, "Topic Q12", List.of("OL1A", "OL2A")),
                new BookTarget("Q3", ABOUT_PLACE, "Label Q3", List.of()));
    }

    @Test
    void organizationWithAnAuthorIdIsNotATarget() {
        place("Q1", REGION);
        staging.topic("Q11", run1);
        staging.topicExternalId("Q11", "P648", "OL1A");
        staging.link("Q1", "P138", "Q11");

        assertThat(repo.targets(REGION)).isEmpty();
    }

    /** The client refuses every other ID, and one refusal would end the run. */
    @Test
    void idsThatOpenLibraryIsNeverAskedForAreLeftOut() {
        town("Q1", REGION);
        for (String value : List.of("place:", "place: ", "person:x", "tacoma", "xplace:y", "PLACE:y")) {
            staging.placeExternalId("Q1", "P3847", value);
        }
        person("Q11", "Q1", "OL1W", "OL2M", "OLA", "ol3A", "OL4A/x", "xOL5A", "OL6A\n", "OL7A");
        person("Q12", "Q1", "OL8W");
        person("Q13", "Q1");

        assertThat(repo.targets(REGION)).containsExactly(
                new BookTarget("Q1", ABOUT_PLACE, "Label Q1", List.of()),
                new BookTarget("Q11", WRITTEN_BY, "Topic Q11", List.of("OL7A")));
    }

    @Test
    void placeWinsOverATopicWithTheSameQid() {
        town("Q1", REGION);
        town("Q2", REGION);
        place("Q3", OTHER_REGION);
        person("Q2", "Q1", "OL1A");
        person("Q3", "Q1", "OL2A");
        town("Q4", REGION);
        person("Q4", "Q1", "OL3A");
        staging.retire("Q4"); // no longer a place to us, so the topic counts

        assertThat(repo.targets(REGION)).extracting(target -> target.qid() + " " + target.relation())
                .containsExactly("Q1 about_place", "Q2 about_place", "Q4 written_by");
    }

    // --- replace ---------------------------------------------------------------------------------

    @Test
    void replaceWritesBooksAndLinksInOrder() {
        BookTarget town = town("Q1", REGION);
        BookTarget person = person("Q11", "Q1", "OL1A");
        Book undated = new Book("OL3W", "A \"quoted\", {odd} title", List.of("Ann, B.", "Null", "null"), null, 0);

        int changed = replace(Map.of(town, List.of(book(2), undated), person, List.of(book(2), book(1))), run1);

        assertThat(changed).as("three books and four links").isEqualTo(7);
        assertThat(rows("""
                select concat_ws('|', work_key, title, authors::text, coalesce(first_publish_year::text, '-'),
                                 source_url, license, source_run_id = %d)
                from staging.book order by work_key""".formatted(run1))).containsExactly(
                "OL1W|Title 1|{\"Author 1\"}|1901|https://openlibrary.org/works/OL1W|none-named|t",
                "OL2W|Title 2|{\"Author 2\"}|1902|https://openlibrary.org/works/OL2W|none-named|t",
                "OL3W|A \"quoted\", {odd} title|{\"Ann, B.\",\"Null\",\"null\"}|-"
                        + "|https://openlibrary.org/works/OL3W|none-named|t");
        assertThat(links()).containsExactly("Q1|1|OL2W|about_place", "Q1|2|OL3W|about_place",
                "Q11|1|OL2W|written_by", "Q11|2|OL1W|written_by");
    }

    @Test
    void replaceWithTheSameDataChangesNothing() {
        BookTarget town = town("Q1", REGION);
        // The second book has no year, so a comparison that fails on null would show.
        Map<BookTarget, List<Book>> books = Map.of(town,
                List.of(book(1), new Book("OL2W", "Undated", List.of("Ann"), null, 1)));
        replace(books, run1);
        jdbc.sql("update staging.book set updated_at = now() - interval '1 day'").update();
        List<String> before = everything();

        assertThat(replace(books, run2)).isZero();

        // The rows hold source_run_id and updated_at, so equal rows mean both were kept.
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void onlyWhatDiffersIsWritten() {
        BookTarget town = town("Q1", REGION);
        replace(Map.of(town, List.of(book(1), book(2), book(3))), run1);

        // The first two swap places, and the third has a new title.
        Book renamed = new Book("OL3W", "New title", book(3).authors(), book(3).firstPublishYear(), 1);
        int changed = replace(Map.of(town, List.of(book(2), book(1), renamed)), run2);

        assertThat(changed).as("two links and a book").isEqualTo(3);
        assertThat(links()).containsExactly(
                "Q1|1|OL2W|about_place", "Q1|2|OL1W|about_place", "Q1|3|OL3W|about_place");
        assertThat(rows("select work_key || ' ' || title || ' ' || source_run_id from staging.book order by 1"))
                .containsExactly("OL1W Title 1 " + run1, "OL2W Title 2 " + run1, "OL3W New title " + run2);
    }

    @Test
    void targetWithoutBooksLosesItsLinks() {
        BookTarget first = town("Q1", REGION);
        BookTarget second = town("Q2", REGION);
        BookTarget third = town("Q3", REGION);
        replace(Map.of(first, List.of(book(1), book(2)), second, List.of(book(1), book(3)),
                third, List.of(book(4))), run1);

        // The second has an empty list, the third is not mentioned.
        int changed = repo.replace(REGION, Set.of("Q1", "Q2", "Q3"),
                Map.of(first, List.of(book(1)), second, List.of()), run2);

        assertThat(changed).as("four links and three books").isEqualTo(7);
        assertThat(links()).containsExactly("Q1|1|OL1W|about_place");
        assertThat(rows("select work_key from staging.book")).containsExactly("OL1W");
    }

    /** Nobody asks for their books any more, so nothing else would ever remove them. */
    @Test
    void itemsThatAreNoTargetAnyMoreLoseTheirBooks() {
        BookTarget kept = town("Q1", REGION);
        BookTarget retired = town("Q2", REGION);
        BookTarget withoutArea = town("Q3", REGION);
        BookTarget unlinked = person("Q11", "Q1", "OL1A");
        BookTarget withoutAuthorId = person("Q12", "Q1", "OL2A");
        replace(Map.of(kept, List.of(book(1)), retired, List.of(book(1)), withoutArea, List.of(book(2)),
                unlinked, List.of(book(3)), withoutAuthorId, List.of(book(4))), run1);
        staging.retire("Q2");
        jdbc.sql("delete from staging.place_external_id where qid = 'Q3'").update();
        jdbc.sql("delete from staging.place_link where dst_qid = 'Q11'").update();
        jdbc.sql("delete from staging.topic_external_id where qid = 'Q12'").update();

        int changed = replace(Map.of(kept, List.of(book(1))), run2);

        assertThat(changed).as("four links and three books").isEqualTo(7);
        assertThat(links()).containsExactly("Q1|1|OL1W|about_place");
        assertThat(rows("select work_key from staging.book")).containsExactly("OL1W");
    }

    /** No region's guard counts these, and no region's own run would ever remove them. */
    @Test
    void itemsOfNoRegionLoseTheirBooksInARunOfAnyRegion() {
        BookTarget town = town("Q1", REGION);
        BookTarget otherTown = town("Q2", OTHER_REGION);
        BookTarget retired = town("Q3", OTHER_REGION);
        BookTarget unlinked = person("Q11", "Q2", "OL1A");
        BookTarget linkedFromRetired = person("Q12", "Q3", "OL2A");
        replace(Map.of(town, List.of(book(1)), otherTown, List.of(book(2)), retired, List.of(book(3)),
                unlinked, List.of(book(4)), linkedFromRetired, List.of(book(5))), run1);
        staging.retire("Q3");
        jdbc.sql("delete from staging.place_link where dst_qid = 'Q11'").update();

        int changed = replace(Map.of(town, List.of(book(1))), run2);

        assertThat(changed).as("three links and three books").isEqualTo(6);
        assertThat(links()).containsExactly("Q1|1|OL1W|about_place", "Q2|1|OL2W|about_place");
    }

    /** Only that region's guard counts them, so only that region's run may remove them. */
    @Test
    void anotherRegionsItemsThatAreNoTargetAnyMoreKeepTheirBooks() {
        BookTarget town = town("Q1", REGION);
        BookTarget withoutArea = town("Q2", OTHER_REGION);
        BookTarget withoutAuthorId = person("Q11", "Q2", "OL1A");
        staging.link("Q1", "P361", "Q2"); // the link does not make a place of the other region ours
        replace(Map.of(town, List.of(book(1)), withoutArea, List.of(book(2)), withoutAuthorId, List.of(book(3))),
                run1);
        jdbc.sql("delete from staging.place_external_id where qid = 'Q2'").update();
        jdbc.sql("delete from staging.topic_external_id where qid = 'Q11'").update();

        assertThat(replace(Map.of(town, List.of(book(1))), run2)).isZero();
        assertThat(links()).hasSize(3);

        assertThat(repo.replace(OTHER_REGION, Set.of(), Map.of(), run2)).as("two links and two books").isEqualTo(4);
        assertThat(links()).containsExactly("Q1|1|OL1W|about_place");
    }

    @Test
    void personSharedByTwoRegionsKeepsBooks() {
        BookTarget town = town("Q1", REGION);
        BookTarget otherTown = town("Q2", OTHER_REGION);
        BookTarget shared = person("Q11", "Q1", "OL1A");
        staging.link("Q2", "P138", "Q11");
        replace(Map.of(town, List.of(book(1)), otherTown, List.of(book(2)), shared, List.of(book(3))), run1);
        jdbc.sql("delete from staging.place_link where src_qid = 'Q1'").update();
        assertThat(repo.targets(REGION)).containsExactly(town);

        assertThat(replace(Map.of(town, List.of(book(1))), run2)).isZero();

        assertThat(links()).containsExactly(
                "Q1|1|OL1W|about_place", "Q11|1|OL3W|written_by", "Q2|1|OL2W|about_place");
    }

    @Test
    void firstDescriptionOfASharedWorkWins() {
        BookTarget first = town("Q1", REGION);
        BookTarget second = town("Q2", REGION);
        Map<BookTarget, List<Book>> books = new LinkedHashMap<>();
        books.put(second, List.of(new Book("OL1W", "Second", List.of("B"), 1902, 9)));
        books.put(first, List.of(new Book("OL1W", "First", List.of("A"), 1901, 1)));

        replace(books, run1);

        assertThat(rows("select title || first_publish_year || authors::text from staging.book"))
                .as("by QID, whatever the order of the map").containsExactly("First1901{A}");
    }

    @Test
    void booksOfAnItemThatIsNoTargetAreRejected() {
        BookTarget town = town("Q1", REGION);
        BookTarget other = town("Q2", REGION);
        replace(Map.of(town, List.of(book(1))), run1);
        List<String> before = everything();

        assertThatThrownBy(() -> repo.replace(REGION, Set.of("Q1"), Map.of(other, List.of(book(2))), run2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Q2");

        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void failedReplaceLeavesStagingAsItWas() {
        BookTarget town = town("Q1", REGION);
        replace(Map.of(town, List.of(book(1))), run1);
        List<String> before = everything();

        // The sixth link is refused after the books are written and the old link is deleted.
        List<Book> six = List.of(book(2), book(3), book(4), book(5), book(6), book(7));
        assertThatThrownBy(() -> replace(Map.of(town, six), run2))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("position");
        assertThat(everything()).isEqualTo(before);

        Book anonymous = new Book("OL2W", "Nobody's", List.of(), 1900, 1);
        assertThatThrownBy(() -> replace(Map.of(town, List.of(anonymous)), run2))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("authors");
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void anotherLicenseIsRefused() {
        replace(Map.of(town("Q1", REGION), List.of(book(1))), run1);

        assertThatThrownBy(() -> jdbc.sql("update staging.book set license = 'CC0-1.0'").update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("license");
    }

    // --- itemsWithBooks --------------------------------------------------------------------------

    @Test
    void itemsWithBooksCountsPlacesAndLinkedTopicsOfTheRegion() {
        BookTarget town = town("Q1", REGION);
        BookTarget retired = town("Q2", REGION);
        BookTarget otherTown = town("Q3", OTHER_REGION);
        BookTarget person = person("Q11", "Q1", "OL1A");
        BookTarget otherPerson = person("Q12", "Q3", "OL2A");
        staging.link("Q1", "P361", "Q3"); // a place, so it counts for its own region only
        assertThat(repo.itemsWithBooks(REGION)).isZero();
        replace(Map.of(town, List.of(book(1), book(2)), retired, List.of(book(1)), otherTown, List.of(book(1)),
                person, List.of(book(3)), otherPerson, List.of(book(3))), run1);
        assertThat(repo.itemsWithBooks(REGION)).isEqualTo(3);

        staging.retire("Q2");

        assertThat(repo.itemsWithBooks(REGION)).isEqualTo(2);
        assertThat(repo.itemsWithBooks(OTHER_REGION)).isEqualTo(2);
    }

    /** They still have their books, and the guard has to see that this run would take them away. */
    @Test
    void itemsWithBooksCountsItemsThatLostTheirIds() {
        BookTarget town = town("Q1", REGION);
        BookTarget person = person("Q11", "Q1", "OL1A");
        replace(Map.of(town, List.of(book(1)), person, List.of(book(2))), run1);
        jdbc.sql("delete from staging.place_external_id").update();
        jdbc.sql("delete from staging.topic_external_id").update();

        assertThat(repo.targets(REGION)).isEmpty();
        assertThat(repo.itemsWithBooks(REGION)).isEqualTo(2);
    }

    // --- helpers ---------------------------------------------------------------------------------

    private void place(String qid, String region) {
        staging.place(qid, 47.6, -122.3, run1);
        jdbc.sql("update staging.place set region_code = :r where qid = :q").param("r", region).param("q", qid)
                .update();
    }

    /** A place with a MusicBrainz area ID. */
    private BookTarget town(String qid, String region) {
        place(qid, region);
        staging.placeExternalId(qid, "P982", "area-of-" + qid);
        return new BookTarget(qid, ABOUT_PLACE, "Label " + qid, List.of());
    }

    /** A human that the place is named after. */
    private BookTarget person(String qid, String linkedFrom, String... openLibraryIds) {
        staging.person(qid, run1);
        staging.link(linkedFrom, "P138", qid);
        for (String id : openLibraryIds) {
            staging.topicExternalId(qid, "P648", id);
        }
        return new BookTarget(qid, WRITTEN_BY, "Topic " + qid, List.of(openLibraryIds));
    }

    /** "Title 3" by "Author 3", from 1903. */
    private static Book book(int number) {
        return new Book("OL" + number + "W", "Title " + number, List.of("Author " + number), 1900 + number, 1);
    }

    /** Replaces the books of exactly the targets given, in a run of {@link #REGION}. */
    private int replace(Map<BookTarget, List<Book>> books, long runId) {
        Set<String> qids = books.keySet().stream().map(BookTarget::qid)
                .collect(Collectors.toSet());
        return repo.replace(REGION, qids, books, runId);
    }

    private List<String> links() {
        return rows("""
                select concat_ws('|', qid, position, work_key, relation) from staging.book_link
                order by qid, position""");
    }

    private List<String> everything() {
        return rows("""
                select b::text from staging.book b
                union all select l::text from staging.book_link l
                order by 1""");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}

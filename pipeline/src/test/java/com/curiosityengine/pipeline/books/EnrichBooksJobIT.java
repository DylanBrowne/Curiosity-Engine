package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.support.RunEndings;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * End to end: real job, real Postgres, and a fake server that plays Open Library's search. Everything on it is
 * invented. Towns are called "Town 1", "Town 2" and so on. The two spies do what the real beans do unless a test
 * makes one fail.
 */
@ExtendWith(OutputCaptureExtension.class)
class EnrichBooksJobIT extends PostgresTestBase {

    private static final String REGION = "it-books";
    private static final String OTHER_REGION = "it-books-other";
    private static final String REGION_WITHOUT_SUFFIX = "it-books-no-suffix";
    private static final String SEARCH = "/search.json";

    private static final FakeWikidataServer SERVER = new FakeWikidataServer();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        for (String region : List.of(REGION, OTHER_REGION, REGION_WITHOUT_SUFFIX)) {
            registry.add("curiosity.regions." + region + ".display-name", () -> region);
            registry.add("curiosity.regions." + region + ".bounds.south", () -> "47");
            registry.add("curiosity.regions." + region + ".bounds.west", () -> "-123");
            registry.add("curiosity.regions." + region + ".bounds.north", () -> "48");
            registry.add("curiosity.regions." + region + ".bounds.east", () -> "-122");
            registry.add("curiosity.regions." + region + ".tile-degrees", () -> "1");
        }
        registry.add("curiosity.regions." + REGION + ".open-library-place-suffix", () -> "(Test.)");
        registry.add("curiosity.regions." + OTHER_REGION + ".open-library-place-suffix", () -> "(Other.)");
        registry.add("curiosity.openlibrary.base-url", () -> SERVER.uri("").toString());
        registry.add("curiosity.openlibrary.min-delay-ms", () -> "0");
        registry.add("curiosity.openlibrary.max-attempts", () -> "1");
    }

    @AfterAll
    static void stopServer() {
        SERVER.close();
    }

    @MockitoSpyBean PipelineRunRepository runs;
    @MockitoSpyBean QualityCheckRepository qualityChecks;
    @Autowired EnrichBooksJob job;
    @Autowired JdbcClient jdbc;

    /** Works by the query that finds them. Like the real search, any other query is answered with no works. */
    private final Map<String, String> works = new ConcurrentHashMap<>();

    private StagingFixtures staging;
    private long fixtureRun;
    private int requestsBefore;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        // The raw table is only ever added to, so forget what earlier tests stored.
        jdbc.sql("delete from raw.openlibrary_result").update();
        fixtureRun = runs.start("enrich-books-it-fixture"); // stands in for the ingest that staged the items
        runs.succeed(fixtureRun);
        SERVER.on(SEARCH, request -> Response.ok("{\"docs\":[%s]}"
                .formatted(works.getOrDefault(request.query().get("q"), ""))));
        requestsBefore = SERVER.requests().size();
    }

    // --- a run that works ------------------------------------------------------------------------

    @Test
    void stagesBooksInOrder(CapturedOutput output) {
        town(1);
        townHas(1, work(1, 5), work(2, 80), work(3, 20), work(4, 1), work(5, 3), work(6, 9),
                work(7, 500, "Town 1 (Test.). City Council."), work(8, 400, "Invented Dept."));
        town(2); // nobody has written about it
        person(1, 1, "OL1A");
        authorHas("OL1A", work(2, 80), work(11, 1), work(12, 2), work(13, 3));

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(links()).as("most editions first; five for a town, without its government's; three for a person")
                .containsExactly("Q77001|1|OL2W|about_place", "Q77001|2|OL3W|about_place", "Q77001|3|OL6W|about_place",
                        "Q77001|4|OL1W|about_place", "Q77001|5|OL5W|about_place",
                        "Q77101|1|OL2W|written_by", "Q77101|2|OL13W|written_by", "Q77101|3|OL12W|written_by");
        assertThat(rows("""
                select concat_ws('|', title, authors::text, first_publish_year, source_url, license)
                from staging.book where work_key = 'OL2W'""")).containsExactly(
                "Title 2|{\"Author 2\"}|1902|https://openlibrary.org/works/OL2W|none-named");
        assertThat(result.counts()).as("3 items, a request and a raw row for each; 7 books and 8 links")
                .isEqualTo(new RunCounts(3, 3, 3, 0, 0, 0, 0, 0, 15));
        assertThat(rows("select key || ' ' || license from raw.openlibrary_result order by id")).containsExactly(
                "subject:place:town_1_(test.) none-named", "subject:place:town_2_(test.) none-named",
                "author:OL1A none-named");
        assertThat(checks(result.runId())).containsExactly("book_item_count_drop|BLOCKING|t|current=0 next=2 min=0");
        assertThat(latestRun())
                .containsEntry("id", result.runId()).containsEntry("job_name", "enrich-books")
                .containsEntry("status", "SUCCEEDED").containsEntry("error_message", null)
                .containsEntry("discovered", 3).containsEntry("fetched", 3).containsEntry("raw_inserted", 3)
                .containsEntry("enriched", 15);
        assertThat(output).contains("towns with books: 1 of 2; people with books: 1 of 1; books linked to them: 7");
    }

    @Test
    void unchangedRerunStoresAndChangesNothing() {
        seedTowns(3);
        person(1, 1, "OL1A");
        authorHas("OL1A", work(1, 5));
        job.run(REGION, false);
        List<String> before = stagedRows();
        assertThat(before).hasSize(7);

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts()).as("all is asked for again, and nothing is new")
                .isEqualTo(new RunCounts(4, 4, 0, 0, 0, 0, 0, 0, 0));
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void ownSubjectIdBeatsTheName() {
        town(1);
        staging.placeExternalId("Q77001", "P3847", "place:old_town");
        townHas(1, work(1, 100));
        works.put("place_key:\"old_town\"", work(2, 1));

        job.run(REGION, false);

        assertThat(queries()).containsExactly("place_key:\"old_town\"");
        assertThat(links()).containsExactly("Q77001|1|OL2W|about_place");
    }

    @Test
    void booksOfAPersonWithSeveralAuthorIdsAreCombined() {
        town(1);
        person(1, 1, "OL2A", "OL1A");
        authorHas("OL1A", work(1, 5), work(2, 30));
        authorHas("OL2A", work(2, 30), work(3, 10), work(4, 1));

        job.run(REGION, false);

        assertThat(links()).containsExactly(
                "Q77101|1|OL2W|written_by", "Q77101|2|OL3W|written_by", "Q77101|3|OL1W|written_by");
    }

    @Test
    void eachKeyIsAskedForOnceAndInAFixedOrder() {
        town(3);
        town(1);
        town(2);
        jdbc.sql("update staging.place set label = 'Town 1' where qid = 'Q77003'").update(); // two of the same name
        person(2, 1, "OL9A", "OL5A");
        person(1, 1, "OL7A", "OL5A"); // Wikidata gives both people one ID
        townHas(1, work(1, 1));
        authorHas("OL5A", work(2, 1));

        EnrichResult result = job.run(REGION, false);

        assertThat(queries()).containsExactly("place_key:\"town_1_(test.)\"", "place_key:\"town_2_(test.)\"",
                "author_key:OL5A", "author_key:OL7A", "author_key:OL9A");
        assertThat(result.counts().discovered()).isEqualTo(5);
        assertThat(result.counts().fetched()).isEqualTo(5);
        assertThat(links()).containsExactly("Q77001|1|OL1W|about_place", "Q77003|1|OL1W|about_place",
                "Q77101|1|OL2W|written_by", "Q77102|1|OL2W|written_by");
    }

    @Test
    void personSharedByTwoRegionsKeepsBooks() {
        seedTowns(5);
        town(6);
        moveToOtherRegion(6);
        person(1, 1, "OL1A");
        staging.link("Q77006", "P138", "Q77101");
        authorHas("OL1A", work(20, 5));
        job.run(REGION, false);
        job.run(OTHER_REGION, false);
        jdbc.sql("delete from staging.place_link where src_qid = 'Q77001'").update();

        EnrichResult result = job.run(REGION, false);

        assertThat(result.counts()).as("the person is not asked for").isEqualTo(
                new RunCounts(5, 5, 0, 0, 0, 0, 0, 0, 0));
        assertThat(links()).hasSize(6).contains("Q77101|1|OL20W|written_by");
    }

    @Test
    void townThatLostItsAreaIdLosesItsBooks() {
        seedTowns(5);
        job.run(REGION, false);
        loseAreaIds(1);

        EnrichResult second = job.run(REGION, false);

        assertThat(second.written()).as("four of five are 80%").isTrue();
        assertThat(second.counts()).as("a book and its link are deleted")
                .isEqualTo(new RunCounts(4, 4, 0, 0, 0, 0, 0, 0, 2));
        assertThat(rows("select qid || ' ' || work_key from staging.book_link order by qid"))
                .containsExactly("Q77002 OL2W", "Q77003 OL3W", "Q77004 OL4W", "Q77005 OL5W");
        assertThat(rows("select work_key from staging.book order by 1"))
                .containsExactly("OL2W", "OL3W", "OL4W", "OL5W");
    }

    // --- a run that fails ------------------------------------------------------------------------

    @Test
    void upstreamFailureLeavesStagingUntouched() {
        seedTowns(3);
        job.run(REGION, false);
        List<String> before = stagedRows();
        townHas(1, work(9, 1));
        SERVER.on(SEARCH, request -> request.query().get("q").contains("town_2") ? Response.status(503)
                : Response.ok("{\"docs\":[" + works.get(request.query().get("q")) + "]}"));
        requestsBefore = SERVER.requests().size();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(UpstreamException.class);

        assertThat(queries()).as("nothing is asked after the failure").hasSize(2);
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 3)
                .containsEntry("fetched", 1).containsEntry("raw_inserted", 1).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains("HTTP 503");
    }

    /** Also what happens after an ingest from before the IDs were stored: there are places, but no IDs. */
    @Test
    void regionWithoutTargetsFails() {
        town(1);
        loseAreaIds(1);

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("run ingest first");

        assertThat(latestRun()).containsEntry("job_name", "enrich-books").containsEntry("status", "FAILED")
                .containsEntry("discovered", 0);
        assertThat(errorMessage()).contains("run ingest first");
        assertThat(queries()).isEmpty();
    }

    /** A wrong address may answer every search with nothing, which must not read as "every book disappeared". */
    @Test
    void noBookAtAllFailsEvenWithAcceptDrop() {
        seedTowns(5);
        job.run(REGION, false);
        List<String> before = stagedRows();
        assertThat(before).hasSize(10);
        works.clear();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("5 towns and people").hasMessageContaining("curiosity.openlibrary.base-url");

        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 5)
                .containsEntry("fetched", 5).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains("5 towns and people");
    }

    @Test
    void regionWithoutSuffixRecordsNoRun() {
        long lastRun = lastRunId();

        assertThatThrownBy(() -> job.run(REGION_WITHOUT_SUFFIX, false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.regions." + REGION_WITHOUT_SUFFIX + ".open-library-place-suffix");

        assertThat(lastRunId()).isEqualTo(lastRun);
    }

    @Test
    void unknownRegionRecordsNoRun() {
        long lastRun = lastRunId();

        assertThatThrownBy(() -> job.run("atlantis", false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("atlantis");

        assertThat(lastRunId()).isEqualTo(lastRun);
    }

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).hasMessageContaining("run ingest first")
                .hasSuppressedException(databaseDown);
    }

    /** Staging has been written by then, although the run log says FAILED. */
    @Test
    void runIsFailedWhenRecordingItsSuccessFails() {
        seedTowns(1);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).succeed(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(links()).hasSize(1);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("enriched", 2);
        assertThat(errorMessage()).isEqualTo(databaseDown.toString());
    }

    @Test
    void logsHowEachRunEnded(CapturedOutput output) {
        seedTenTownsAndLose(3);
        Object succeeded = latestRun().get("id");
        long stopped = job.run(REGION, false).runId();
        doThrow(new DataAccessResourceFailureException("database down")).when(qualityChecks).saveAll(anyLong(), any());
        assertThatThrownBy(() -> job.run(REGION, false)).hasMessage("database down");
        Object failed = latestRun().get("id");

        assertThat(RunEndings.of(EnrichBooksJob.class, output)).containsExactly(
                "INFO Run " + succeeded + " succeeded: " + new RunCounts(10, 10, 10, 0, 0, 0, 0, 0, 20)
                        + ". towns with books: 10 of 10; people with books: 0 of 0; books linked to them: 10",
                "ERROR Run " + stopped + " stopped by the drop guard, staging left unchanged: "
                        + "book_item_count_drop: 7 of 10 (70%) < 80%"
                        + ". It found towns with books: 7 of 10; people with books: 0 of 0; books linked to them: 7",
                "ERROR Run " + failed + " failed after " + new RunCounts(10, 10, 0, 0, 0, 0, 0, 0, 0));
    }

    // --- drop guard ------------------------------------------------------------------------------

    @Test
    void exactly80PercentIsWritten() {
        seedTenTownsAndLose(2);

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly("book_item_count_drop|BLOCKING|t|current=10 next=8 min=8");
        assertThat(links()).hasSize(8);
    }

    @Test
    void below80PercentIsNotWritten() {
        List<String> before = seedTenTownsAndLose(3);

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isFalse();
        assertThat(result.checks()).extracting(c -> c.name() + " " + c.passed())
                .containsExactly("book_item_count_drop false");
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(checks(result.runId())).containsExactly("book_item_count_drop|BLOCKING|f|current=10 next=7 min=8");
        assertThat(result.counts()).as("raw is history, so it keeps the empty replies")
                .isEqualTo(new RunCounts(10, 10, 3, 0, 0, 0, 0, 0, 0));
        assertThat(latestRun()).containsEntry("id", result.runId()).containsEntry("status", "FAILED")
                .containsEntry("error_message", "book_item_count_drop: 7 of 10 (70%) < 80%")
                .containsEntry("raw_inserted", 3).containsEntry("enriched", 0);
    }

    @Test
    void acceptDropWritesFewerItems() {
        seedTenTownsAndLose(3);

        EnrichResult result = job.run(REGION, true);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly(
                "book_item_count_drop|BLOCKING|t|current=10 next=7 min=8; overridden by --accept-drop");
        assertThat(links()).hasSize(7);
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("error_message", null);
    }

    /** These towns are not asked for any more, so only the comparison with the whole region shows the loss. */
    @Test
    void idsLostInWikidataStopTheRunToo() {
        seedTowns(10);
        job.run(REGION, false);
        List<String> before = stagedRows();
        loseAreaIds(3);

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isFalse();
        assertThat(checks(result.runId())).containsExactly("book_item_count_drop|BLOCKING|f|current=10 next=7 min=8");
        assertThat(stagedRows()).isEqualTo(before);
    }

    /** Otherwise the other region's run would delete what this region's guard has just protected. */
    @Test
    void otherRegionsLossIsLeftToItsOwnGuard() {
        seedTowns(10);
        town(11);
        moveToOtherRegion(11);
        works.put("place_key:\"town_11_(other.)\"", work(11, 1));
        job.run(REGION, false);
        job.run(OTHER_REGION, false);
        List<String> before = stagedRows();
        assertThat(links()).hasSize(11);
        loseAreaIds(3);
        assertThat(job.run(REGION, false).written()).isFalse();

        EnrichResult other = job.run(OTHER_REGION, false);

        assertThat(other.written()).isTrue();
        assertThat(other.counts().enriched()).isZero();
        assertThat(stagedRows()).isEqualTo(before);
        EnrichResult again = job.run(REGION, false);
        assertThat(again.written()).isFalse();
        assertThat(checks(again.runId())).containsExactly("book_item_count_drop|BLOCKING|f|current=10 next=7 min=8");
    }

    @Test
    void guardMessageStaysFirstWhenRecordingTheCheckFails() {
        List<String> before = seedTenTownsAndLose(3);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(errorMessage()).isEqualTo("book_item_count_drop: 7 of 10 (70%) < 80%; then " + databaseDown);
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void guardMessageStaysFirstWhenMarkingTheRunFailedFailsOnce() {
        List<String> before = seedTenTownsAndLose(3);
        RuntimeException blip = new DataAccessResourceFailureException("blip");
        doThrow(blip).doCallRealMethod().when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(blip);

        assertThat(latestRun()).containsEntry("status", "FAILED");
        assertThat(errorMessage()).isEqualTo("book_item_count_drop: 7 of 10 (70%) < 80%; then " + blip);
        assertThat(stagedRows()).isEqualTo(before);
    }

    // --- scenario --------------------------------------------------------------------------------

    /** Towns 1 to {@code count}, each with one book of the same number. */
    private void seedTowns(int count) {
        IntStream.rangeClosed(1, count).forEach(i -> {
            town(i);
            townHas(i, work(i, 1));
        });
    }

    /**
     * A successful run with ten towns, after which Open Library no longer has a book on the first {@code lost}.
     *
     * @return the staging rows of the successful run
     */
    private List<String> seedTenTownsAndLose(int lost) {
        seedTowns(10);
        assertThat(job.run(REGION, false).written()).isTrue();
        assertThat(links()).hasSize(10);
        IntStream.rangeClosed(1, lost).forEach(this::townHas);
        return stagedRows();
    }

    private void loseAreaIds(int count) {
        IntStream.rangeClosed(1, count).forEach(i ->
                jdbc.sql("delete from staging.place_external_id where qid = :q").param("q", townQid(i)).update());
    }

    private void town(int number) {
        staging.place(townQid(number), 47.6, -122.3, fixtureRun);
        jdbc.sql("update staging.place set region_code = :region, label = :label where qid = :qid")
                .param("region", REGION).param("label", "Town " + number).param("qid", townQid(number)).update();
        staging.placeExternalId(townQid(number), "P982", "area-" + number);
    }

    private void moveToOtherRegion(int town) {
        jdbc.sql("update staging.place set region_code = :other where qid = :qid")
                .param("other", OTHER_REGION).param("qid", townQid(town)).update();
    }

    /** Someone the town is named after. */
    private void person(int number, int town, String... authorIds) {
        String qid = "Q" + (77100 + number);
        staging.person(qid, fixtureRun);
        staging.link(townQid(town), "P138", qid);
        for (String id : authorIds) {
            staging.topicExternalId(qid, "P648", id);
        }
    }

    private void townHas(int number, String... found) {
        works.put("place_key:\"town_%d_(test.)\"".formatted(number), String.join(",", found));
    }

    private void authorHas(String authorId, String... found) {
        works.put("author_key:" + authorId, String.join(",", found));
    }

    /** "Title 3" by "Author 3", from 1903. */
    private static String work(int number, int editions) {
        return work(number, editions, "Author " + number);
    }

    private static String work(int number, int editions, String author) {
        return ("{\"key\":\"/works/OL%1$dW\",\"title\":\"Title %1$d\",\"author_name\":[\"%2$s\"],"
                + "\"first_publish_year\":%3$d,\"edition_count\":%4$d}")
                .formatted(number, author, 1900 + number, editions);
    }

    private static String townQid(int number) {
        return "Q" + (77000 + number);
    }

    // --- assertion helpers -----------------------------------------------------------------------

    /** What Open Library was asked for since the test began, in order. */
    private List<String> queries() {
        return SERVER.requests().stream().skip(requestsBefore).map(Request::query).map(query -> query.get("q"))
                .toList();
    }

    private List<String> links() {
        return rows("""
                select concat_ws('|', qid, position, work_key, relation) from staging.book_link
                order by qid, position""");
    }

    /** All rows this job stages with every column, so equal lists mean that nothing was written. */
    private List<String> stagedRows() {
        return Stream.of("staging.book", "staging.book_link")
                .flatMap(table -> rows("select t::text from " + table + " t order by 1").stream()).toList();
    }

    private List<String> checks(long runId) {
        return jdbc.sql("""
                select concat_ws('|', check_name, severity, passed, detail) from ops.quality_check_result
                where run_id = :run""").param("run", runId).query(String.class).list();
    }

    private Map<String, Object> latestRun() {
        return jdbc.sql("select * from ops.pipeline_runs where region_code = :region order by id desc limit 1")
                .param("region", REGION).query().singleRow();
    }

    private String errorMessage() {
        return (String) latestRun().get("error_message");
    }

    private long lastRunId() {
        return jdbc.sql("select last_value from ops.pipeline_runs_id_seq").query(Long.class).single();
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}

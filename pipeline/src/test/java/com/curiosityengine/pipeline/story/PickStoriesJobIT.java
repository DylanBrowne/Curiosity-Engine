package com.curiosityengine.pipeline.story;

import static com.curiosityengine.pipeline.story.FakePicker.NO_ANSWER;
import static com.curiosityengine.pipeline.story.FakePicker.pick;
import static com.curiosityengine.pipeline.story.FakePicker.says;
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
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** End to end: real job, real Postgres, and a picker that says what each test needs. No model is called. */
@ExtendWith(OutputCaptureExtension.class)
@Import(PickStoriesJobIT.Picker.class)
class PickStoriesJobIT extends PostgresTestBase {

    @TestConfiguration
    static class Picker {
        @Bean
        FakePicker fakePicker() {
            return new FakePicker();
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.stories.retry-delay-ms", () -> "0");
    }

    @Autowired PickStoriesJob job;
    @Autowired FakePicker picker;
    @MockitoSpyBean PipelineRunRepository runs;
    @MockitoSpyBean QualityCheckRepository qualityChecks;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long fixtureRun;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        jdbc.sql("delete from staging.story_hook").update();
        jdbc.sql("delete from raw.story_answer").update(); // only ever added to, so forget earlier tests
        fixtureRun = runs.start("pick-stories-it-fixture");
        runs.succeed(fixtureRun);
        picker.reset();
    }

    // --- a run that works ------------------------------------------------------------------------

    @Test
    void hookIsTheExactSentence(CapturedOutput output) {
        place(1, "It opened in 1900. A fire \"ate\" the roof in 1902! It was rebuilt.");
        place(2);
        place(3);
        picker.reply("Q81001", pick(2));
        picker.reply("Q81002", says("{\"destination\": false, \"sentence\": 1}"));
        picker.reply("Q81003", says("{\"destination\": true, \"sentence\": null}"));

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(rows("""
                select concat_ws('|', qid, sentence, sentence_no, revision_id, source_url, license, model,
                                 prompt_version, source_run_id)
                from staging.story_hook"""))
                .containsExactly("Q81001|A fire \"ate\" the roof in 1902!|2|42|"
                        + "https://en.wikipedia.org/wiki/Title_Q81001|CC-BY-SA-4.0|fake-model|1|" + result.runId());
        assertThat(rows("""
                select concat_ws('|', qid, revision_id, model, prompt_version, run_id, answer ->> 'sentence',
                                 length(input_sha256))
                from raw.story_answer order by qid"""))
                .containsExactly("Q81001|42|fake-model|1|" + result.runId() + "|2|64",
                        "Q81002|42|fake-model|1|" + result.runId() + "|1|64",
                        "Q81003|42|fake-model|1|" + result.runId() + "|64");
        assertThat(result.counts()).isEqualTo(new RunCounts(3, 3, 3, 0, 0, 0, 0, 0, 1));
        assertThat(checks(result.runId())).containsExactly("story_hook_count_drop|BLOCKING|t|current=0 next=1 min=0");
        assertThat(latestRun())
                .containsEntry("id", result.runId()).containsEntry("job_name", "pick-stories")
                .containsEntry("region_code", null).containsEntry("status", "SUCCEEDED")
                .containsEntry("error_message", null).containsEntry("discovered", 3).containsEntry("fetched", 3)
                .containsEntry("raw_inserted", 3).containsEntry("enriched", 1);
        assertThat(output).contains(
                "stored answers: 0; asked: 3; hooks: 1; none: 2; rejected: 0; skipped: 0");
    }

    @Test
    void unchangedRerunAsksNothing(CapturedOutput output) {
        places(3);
        job.run(false);
        List<String> before = stagedRows();
        picker.asked.clear();

        EnrichResult second = job.run(false);

        assertThat(picker.asked).isEmpty();
        assertThat(second.counts()).isEqualTo(new RunCounts(3, 0, 0, 0, 0, 0, 0, 0, 3));
        assertThat(stagedRows()).as("rows that did not change are left alone").isEqualTo(before);
        assertThat(output).contains("stored answers: 3; asked: 0; hooks: 3;");
    }

    @Test
    void changedSummaryIsAskedAgain() {
        places(2);
        job.run(false);
        summaryBecomes(1, 43, "A new first sentence. And a second.");
        picker.asked.clear();

        job.run(false);

        assertThat(picker.asked).containsExactly("Q81001");
        assertThat(hooks()).containsExactly("Q81001|A new first sentence.|43", "Q81002|Story 2.|42");
        assertThat(answerCount()).isEqualTo(3);
    }

    @Test
    void newRevisionWithTheSameTextMovesTheHook() {
        places(1);
        job.run(false);
        jdbc.sql("""
                update staging.wikipedia_summary
                set revision_id = 43, source_url = 'https://en.wikipedia.org/wiki/Moved'""").update();
        picker.asked.clear();

        job.run(false);

        assertThat(picker.asked).isEmpty();
        assertThat(rows("select concat_ws('|', revision_id, source_url) from staging.story_hook"))
                .containsExactly("43|https://en.wikipedia.org/wiki/Moved");
        assertThat(rows("select revision_id::text from raw.story_answer")).containsExactly("42");
    }

    @Test
    void newPromptVersionIsAskedAgain() {
        places(2);
        job.run(false);
        picker.asked.clear();
        picker.promptVersion = 2;

        job.run(false);

        assertThat(picker.asked).containsExactly("Q81001", "Q81002");
        assertThat(rows("select distinct prompt_version::text from staging.story_hook")).containsExactly("2");
        assertThat(answerCount()).isEqualTo(4);
    }

    @Test
    void newModelIsAskedAgain() {
        places(2);
        job.run(false);
        picker.asked.clear();
        picker.model = "other-model";

        job.run(false);

        assertThat(picker.asked).containsExactly("Q81001", "Q81002");
        assertThat(rows("select distinct model from staging.story_hook")).containsExactly("other-model");
    }

    @Test
    void placeThatLeftTheListLosesItsHook() {
        places(5);
        job.run(false);
        staging.retire("Q81002");

        job.run(false);

        assertThat(hooks()).extracting(row -> row.substring(0, 6))
                .containsExactly("Q81001", "Q81003", "Q81004", "Q81005");
    }

    // --- answers that are no good ----------------------------------------------------------------

    @Test
    void outOfRangeAnswerIsStoredRejectedAndNotAskedAgain() {
        places(2);
        picker.reply("Q81002", pick(7));

        EnrichResult first = job.run(false);
        picker.asked.clear();
        EnrichResult second = job.run(false);

        assertThat(picker.asked).isEmpty();
        assertThat(answerCount()).isEqualTo(2);
        assertThat(hooks()).containsExactly("Q81001|Story 1.|42");
        for (EnrichResult result : List.of(first, second)) {
            assertThat(result.counts().rejected()).isEqualTo(1);
            assertThat(rejections(result.runId()))
                    .containsExactly("story|Q81002|story: sentence number out of range");
        }
    }

    @Test
    void replyThatIsNotJsonIsStoredAsAString() {
        places(2);
        picker.reply("Q81002", says("I cannot help with that."));

        EnrichResult result = job.run(false);

        assertThat(rows("select answer::text from raw.story_answer where qid = 'Q81002'"))
                .containsExactly("\"I cannot help with that.\"");
        assertThat(rejections(result.runId())).containsExactly("story|Q81002|story: not a JSON object");
    }

    /** jsonb holds no U+0000, neither as a character nor as an escape, and no half of a surrogate pair. */
    @Test
    void replyThatJsonbRefusesIsStoredAndRejected() {
        places(6);
        picker.reply("Q81002", says("{\"destination\": true, \"sentence\": 1, \"why\": \"a\\u0000b\"}"));
        picker.reply("Q81003", says("nothing\u0000here"));
        picker.reply("Q81004", says("{\"destination\": true, \"sentence\": 1, \"why\": \"\\ud800\"}"));
        // Not JSON as it came, and it must not become JSON by the replacing of the character.
        picker.reply("Q81005", says("{\"destination\": true, \"sentence\": 1, \"why\": \"a\u0000b\"}"));
        picker.reply("Q81006", says("[".repeat(20_000))); // deeper than Postgres can read

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(rows("select jsonb_typeof(answer) from raw.story_answer order by qid"))
                .containsExactly("object", "string", "string", "string", "string", "string");
        assertThat(result.counts().rejected()).isEqualTo(5);
        assertThat(hooks()).containsExactly("Q81001|Story 1.|42");
    }

    @Test
    void everyAnswerRejectedFailsEvenWithAcceptDrop() {
        places(2);
        job.run(false);
        List<String> before = stagedRows();
        picker.promptVersion = 2;
        picker.replyToAll(says("no"));

        assertThatThrownBy(() -> job.run(true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("every one of the 2 stored answers was rejected");

        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("rejected", 2);
        assertThat(rejections((long) latestRun().get("id"))).hasSize(2);
    }

    @Test
    void runWhoseRejectionsCannotBeWrittenLeavesStagingAsItWas() {
        places(3);
        job.run(false);
        List<String> before = stagedRows();
        picker.promptVersion = 2;
        picker.reply("Q81002", pick(9));
        jdbc.sql("""
                create function ops.refuse_story() returns trigger language plpgsql
                as $$ begin raise exception 'no rejections today'; end $$""").update();
        jdbc.sql("""
                create trigger refuse_story before insert on ops.rejected_record
                for each row when (new.source = 'story') execute function ops.refuse_story()""").update();
        try {
            assertThatThrownBy(() -> job.run(true)).hasMessageContaining("no rejections today");
        } finally {
            jdbc.sql("drop trigger refuse_story on ops.rejected_record").update();
            jdbc.sql("drop function ops.refuse_story()").update();
        }

        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED");
    }

    @Test
    void everyAnswerNoneIsAValidResult() {
        places(2);
        picker.replyToAll(says("{\"destination\": false}"));

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(hooks()).isEmpty();
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("enriched", 0);
    }

    @Test
    void noTargetsFailsEvenWithAcceptDrop() {
        assertThatThrownBy(() -> job.run(true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("run enrich first");

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 0);
    }

    // --- no answer -------------------------------------------------------------------------------

    @Test
    void noAnswerIsSkippedAndAskedNextTime() {
        places(4);
        picker.reply("Q81002", NO_ANSWER);

        EnrichResult first = job.run(false);

        assertThat(picker.asked).as("two attempts, then on to the next place")
                .containsExactly("Q81001", "Q81002", "Q81002", "Q81003", "Q81004");
        assertThat(first.written()).isTrue();
        assertThat(first.counts()).isEqualTo(new RunCounts(4, 3, 3, 0, 0, 1, 0, 0, 3));

        picker.reset();
        EnrichResult second = job.run(false);

        assertThat(picker.asked).containsExactly("Q81002");
        assertThat(second.counts()).isEqualTo(new RunCounts(4, 1, 1, 0, 0, 0, 0, 0, 4));
    }

    @Test
    void answerOnTheSecondAttemptCounts() {
        places(1);
        picker.reply("Q81001", target -> {
            if (picker.asked.size() == 1) {
                throw new StoryPicker.NoAnswerException("overloaded");
            }
            return "{\"destination\": true, \"sentence\": 1}";
        });

        EnrichResult result = job.run(false);

        assertThat(result.counts()).isEqualTo(new RunCounts(1, 1, 1, 0, 0, 0, 0, 0, 1));
    }

    @Test
    void changedPlaceWithoutAnAnswerLosesItsHook() {
        places(5);
        job.run(false);
        summaryBecomes(2, 43, "Other text.");
        picker.reply("Q81002", NO_ANSWER);

        job.run(false);

        assertThat(hooks()).extracting(row -> row.substring(0, 6))
                .containsExactly("Q81001", "Q81003", "Q81004", "Q81005");
    }

    @Test
    void moreThanAQuarterSkippedStopsTheRun() {
        places(8);
        List<String> before = stageHooksThenAskAllAgain();
        for (int i : new int[] {1, 2, 3}) {
            picker.reply("Q8100" + i, NO_ANSWER);
        }

        assertThatThrownBy(() -> job.run(true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("3 of 8 places got no answer, more than 25%");

        assertThat(picker.asked).as("the rest is not asked").doesNotContain("Q81004");
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("skipped", 3);
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void tenPlacesInARowWithoutAnAnswerStopTheRun() {
        places(60);
        List<String> before = stageHooksThenAskAllAgain();
        picker.replyToAll(NO_ANSWER);
        picker.reply("Q81001", pick(1));

        assertThatThrownBy(() -> job.run(false)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("10 places in a row got no answer");

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("skipped", 10);
        assertThat(rows("select qid from raw.story_answer where prompt_version = 2"))
                .as("what was answered before the stop is kept").containsExactly("Q81001");
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void anAnswerEndsTheRowOfSkips() {
        places(80);
        IntStream.rangeClosed(1, 18).filter(i -> i != 10)
                .forEach(i -> picker.reply(qid(i), NO_ANSWER));

        EnrichResult result = job.run(false);

        assertThat(result.counts().skipped()).isEqualTo(17);
    }

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(false)).hasMessageContaining("run enrich first")
                .hasSuppressedException(databaseDown);
    }

    @Test
    void crashKeepsTheAnswersSoFar() {
        places(3);
        List<String> before = stageHooksThenAskAllAgain();
        picker.reply("Q81003", target -> {
            throw new IllegalStateException("picker broke");
        });

        assertThatThrownBy(() -> job.run(false)).hasMessage("picker broke");

        assertThat(rows("select qid from raw.story_answer where prompt_version = 2 order by qid"))
                .containsExactly("Q81001", "Q81002");
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("fetched", 2)
                .containsEntry("raw_inserted", 2);

        picker.reset();
        picker.promptVersion = 2;
        job.run(false);

        assertThat(picker.asked).containsExactly("Q81003");
        assertThat(hooks()).hasSize(3);
    }

    @Test
    void progressIsLoggedEveryHundredQuestions(CapturedOutput output) {
        places(201);

        job.run(false);

        assertThat(output).contains("asked 100 of 201 places").contains("asked 200 of 201 places")
                .doesNotContain("\"destination\"");
    }

    /** Staging has been written by then, although the run log says FAILED. */
    @Test
    void runIsFailedWhenRecordingItsSuccessFails() {
        places(1);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).succeed(anyLong(), any());

        assertThatThrownBy(() -> job.run(false)).isSameAs(databaseDown);

        assertThat(hooks()).hasSize(1);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("enriched", 1)
                .containsEntry("error_message", databaseDown.toString());
    }

    // --- the drop guard --------------------------------------------------------------------------

    @Test
    void fewerThan80PercentIsBlockedAndStagingIsKept() {
        places(10);
        job.run(false);
        List<String> before = stagedRows();
        picker.promptVersion = 2;
        picker.reply("Q81001", pick(9));
        picker.reply("Q81002", says("{\"destination\": false}"));
        picker.reply("Q81003", says("{\"destination\": false}"));

        EnrichResult result = job.run(false);

        assertThat(result.written()).isFalse();
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(checks(result.runId()))
                .containsExactly("story_hook_count_drop|BLOCKING|f|current=10 next=7 min=8");
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("enriched", 0)
                .containsEntry("rejected", 1)
                .containsEntry("error_message", "story_hook_count_drop: 7 of 10 (70%) < 80%");
        assertThat(rejections(result.runId()))
                .containsExactly("story|Q81001|story: sentence number out of range");

        EnrichResult accepted = job.run(true);

        assertThat(accepted.written()).isTrue();
        assertThat(hooks()).hasSize(7);
    }

    @Test
    void exactly80PercentPasses() {
        places(10);
        job.run(false);
        staging.retire("Q81001");
        staging.retire("Q81002");

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(hooks()).hasSize(8);
    }

    @Test
    void guardMessageStaysFirstWhenRecordingTheCheckFails() {
        List<String> before = stageTenHooksAndLoseThreePlaces();
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> job.run(false)).isSameAs(databaseDown);

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("error_message",
                "story_hook_count_drop: 7 of 10 (70%) < 80%; then " + databaseDown);
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void guardMessageStaysFirstWhenMarkingTheRunFailedFailsOnce() {
        List<String> before = stageTenHooksAndLoseThreePlaces();
        RuntimeException blip = new DataAccessResourceFailureException("blip");
        doThrow(blip).doCallRealMethod().when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(false)).isSameAs(blip);

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("error_message",
                "story_hook_count_drop: 7 of 10 (70%) < 80%; then " + blip);
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void logsHowEachRunEnded(CapturedOutput output) {
        stageTenHooksAndLoseThreePlaces();
        Object succeeded = latestRun().get("id");

        long stopped = job.run(false).runId();

        assertThat(RunEndings.of(PickStoriesJob.class, output)).containsExactly(
                "INFO Run " + succeeded + " succeeded: " + new RunCounts(10, 10, 10, 0, 0, 0, 0, 0, 10)
                        + ". stored answers: 0; asked: 10; hooks: 10; none: 0; rejected: 0; skipped: 0",
                "ERROR Run " + stopped + " stopped by the drop guard, staging left unchanged: "
                        + "story_hook_count_drop: 7 of 10 (70%) < 80%"
                        + ". It found stored answers: 7; asked: 0; hooks: 7; none: 0; rejected: 0; skipped: 0");
    }

    // --- helpers ---------------------------------------------------------------------------------

    /** @return the staging rows of the run with ten hooks */
    private List<String> stageTenHooksAndLoseThreePlaces() {
        places(10);
        assertThat(job.run(false).written()).isTrue();
        IntStream.rangeClosed(1, 3).forEach(number -> staging.retire(qid(number)));
        return stagedRows();
    }

    /** Fills staging by a run, then sets a picker version that has no stored answers. */
    private List<String> stageHooksThenAskAllAgain() {
        job.run(false);
        picker.asked.clear();
        picker.promptVersion = 2;
        return stagedRows();
    }

    private static String qid(int number) {
        return "Q" + (81000 + number);
    }

    private void places(int count) {
        IntStream.rangeClosed(1, count).forEach(this::place);
    }

    private void place(int number) {
        place(number, "Story " + number + ".");
    }

    private void place(int number, String extract) {
        staging.place(qid(number), 47.6, -122.3, fixtureRun);
        staging.summary(qid(number), ".", fixtureRun);
        summaryBecomes(number, 42, extract);
    }

    private void summaryBecomes(int number, long revision, String extract) {
        jdbc.sql("update staging.wikipedia_summary set extract = :e, revision_id = :r where qid = :q")
                .param("e", extract).param("r", revision).param("q", qid(number)).update();
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }

    private List<String> hooks() {
        return rows("select concat_ws('|', qid, sentence, revision_id) from staging.story_hook order by qid");
    }

    private List<String> stagedRows() {
        return rows("select h::text from staging.story_hook h order by qid");
    }

    private int answerCount() {
        return jdbc.sql("select count(*) from raw.story_answer").query(Integer.class).single();
    }

    private List<String> checks(long runId) {
        return rows("""
                select concat_ws('|', check_name, severity, passed, detail) from ops.quality_check_result
                where run_id = %d order by check_name""".formatted(runId));
    }

    private List<String> rejections(long runId) {
        return rows("""
                select concat_ws('|', source, qid, reason) from ops.rejected_record
                where run_id = %d order by qid""".formatted(runId));
    }

    private Map<String, Object> latestRun() {
        return jdbc.sql("select * from ops.pipeline_runs order by id desc limit 1").query().singleRow();
    }
}

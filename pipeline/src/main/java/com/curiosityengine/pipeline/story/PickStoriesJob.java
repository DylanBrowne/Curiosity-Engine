package com.curiosityengine.pipeline.story;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.raw.RawStoryRepository;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.staging.RejectionSource;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stages a history hook for the places whose Wikipedia summary holds a story: the sentence that the
 * {@link StoryPicker} picks. Global, like {@code enrich}: logged as job {@value #JOB_NAME} with no region.
 *
 * <p>Flow: record run start; load the places and their sentences; ask the picker about those with no stored answer and
 * store every reply in raw at once; derive all hooks from the stored answers, in memory; run the {@link DropGuard};
 * <b>write</b> staging in one transaction; record success.
 *
 * <p><b>Asked once.</b> A stored answer counts for the same label, description and sentences, the same model and the
 * same prompt version, also if it is no good. So a run over unchanged places asks nothing, and staging can be rebuilt
 * without the picker.
 *
 * <p><b>Staging holds what follows from now.</b> A place with no answer for its present text has no hook, even if it
 * had one for an older text, until a later run gets an answer.
 *
 * <p><b>No answer.</b> A place still without a reply after the attempts is <em>skipped</em> and asked again next time.
 * As soon as more than {@value #MAX_SKIPPED_PERCENT}% of all places are skipped, or {@value #MAX_SKIPPED_IN_A_ROW} in
 * a row, the run fails without asking about the rest: a stopped model service must not take hours.
 * A fault that every place would meet, such as no credential, fails the run at the first one.
 *
 * <p><b>Failure and re-runs.</b> A run also fails if there is no place to pick for, or if every stored answer is
 * rejected, even with {@code --accept-drop}. A run that fails, or that the guard stops, leaves staging exactly as it
 * was. Stored answers stay, so running the job again is always safe.
 *
 * <p><b>Drop guard.</b> It compares the hooks staged now with those this run would stage. After a change of model or
 * prompt version a larger drop is normal, because another picker says none more or less often;
 * {@code --accept-drop} is the way past it.
 */
@Component
public class PickStoriesJob {

    public static final String JOB_NAME = "pick-stories";
    private static final int MAX_SKIPPED_PERCENT = 25;
    private static final int MAX_SKIPPED_IN_A_ROW = 10;
    private static final int PROGRESS_EVERY = 100;
    private static final long MAX_PAUSE_MS = 60_000;
    private static final Logger log = LoggerFactory.getLogger(PickStoriesJob.class);

    private final Optional<StoryPicker> picker;
    private final StoryTargets targets;
    private final StoryProperties props;
    private final RawStoryRepository raw;
    private final StagedStoryRepository staging;
    private final StagedPlaceRepository rejections;
    private final QualityCheckRepository qualityChecks;
    private final PipelineRunRepository runs;

    /** @param picker empty while no model is configured; the job then cannot run, and everything else still works */
    PickStoriesJob(Optional<StoryPicker> picker, StoryTargets targets, StoryProperties props, RawStoryRepository raw,
            StagedStoryRepository staging, StagedPlaceRepository rejections, QualityCheckRepository qualityChecks,
            PipelineRunRepository runs) {
        this.picker = picker;
        this.targets = targets;
        this.props = props;
        this.raw = raw;
        this.staging = staging;
        this.rejections = rejections;
        this.qualityChecks = qualityChecks;
        this.runs = runs;
    }

    public boolean hasPicker() {
        return picker.isPresent();
    }

    /**
     * Runs the job and returns what it did.
     *
     * @param acceptDrop let the run write staging even if the drop guard's check fails ({@code --accept-drop})
     * @return the result; {@code written} is false when the drop guard stopped the run, which is then FAILED
     * @throws IllegalStateException if no picker is configured (before any run is recorded)
     * @throws RuntimeException      whatever stopped the run, after it has been recorded as FAILED
     */
    public EnrichResult run(boolean acceptDrop) {
        StoryPicker chosen = picker.orElseThrow(() -> new IllegalStateException("no story picker is configured"));
        long runId = runs.start(JOB_NAME);
        Counter counter = new Counter();
        String guardMessage = null; // set once the drop guard has stopped the run
        try {
            List<StoryTarget> places = targets.all();
            counter.discovered = places.size();
            if (places.isEmpty()) {
                throw new IllegalStateException("no place has a sentence to pick from; run enrich first");
            }
            String model = chosen.model();
            int promptVersion = chosen.promptVersion();
            Map<String, String> hashes = places.stream()
                    .collect(Collectors.toMap(StoryTarget::qid, StoryTarget::inputSha256));

            Map<String, String> stored = raw.answers(hashes, model, promptVersion);
            List<StoryTarget> unanswered = places.stream().filter(p -> !stored.containsKey(p.qid())).toList();
            log.info("Run {}: {} places, {} to ask {} (prompt version {}) about", runId, places.size(),
                    unanswered.size(), model, promptVersion);
            ask(chosen, model, promptVersion, unanswered, hashes, places.size(), runId, counter);

            Derived derived = derive(places, raw.answers(hashes, model, promptVersion), model, promptVersion);
            // Before staging is written: a run that fails must leave staging as it was.
            recordRejections(derived, runId, counter);
            String summary = "stored answers: %d; asked: %d; hooks: %d; none: %d; rejected: %d; skipped: %d".formatted(
                    stored.size(), unanswered.size(), derived.hooks().size(), derived.none(),
                    derived.rejected().size(), counter.skipped);
            if (!derived.rejected().isEmpty() && derived.hooks().isEmpty() && derived.none() == 0) {
                // The fault is the picker's, not the places'. That must not read as "every hook disappeared".
                throw new IllegalStateException("every one of the " + derived.rejected().size()
                        + " stored answers was rejected; check the story picker");
            }

            DropCheck drop = new DropCheck(DropGuard.STORY_HOOK_COUNT_DROP, staging.count(), derived.hooks().size());
            QualityCheckResult check = DropGuard.check(drop, acceptDrop);
            if (!check.passed()) {
                guardMessage = DropGuard.failureMessage(List.of(drop));
            }
            qualityChecks.saveAll(runId, List.of(check));
            if (guardMessage != null) {
                RunCounts counts = counter.snapshot();
                runs.fail(runId, counts, guardMessage);
                log.error("Run {} stopped by the drop guard, staging left unchanged: {}. It found {}", runId,
                        guardMessage, summary);
                return new EnrichResult(runId, false, List.of(check), counts);
            }

            staging.replace(derived.hooks(), runId);
            counter.enriched = derived.hooks().size();
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}. {}", runId, counts, summary);
            return new EnrichResult(runId, true, List.of(check), counts);
        } catch (RuntimeException e) {
            try {
                // If the guard stopped the run, its verdict stays first: recording it is what failed.
                String message = guardMessage == null ? e.toString() : guardMessage + "; then " + e;
                runs.fail(runId, counter.snapshot(), message);
            } catch (RuntimeException recordingFailed) {
                // Often the same outage (database down). Keep the real cause on top.
                e.addSuppressed(recordingFailed);
            }
            log.error("Run {} failed after {}", runId, counter.snapshot(), e);
            throw e;
        }
    }

    /**
     * Asks about each place in turn and stores each reply before the next question.
     *
     * @param allPlaces how many places there are, those with a stored answer included
     * @throws IllegalStateException as soon as too many places are skipped
     */
    private void ask(StoryPicker chosen, String model, int promptVersion, List<StoryTarget> places,
            Map<String, String> hashes, int allPlaces, long runId, Counter counter) {
        int asked = 0;
        int skippedInARow = 0;
        for (StoryTarget place : places) {
            Optional<String> reply = replyFor(chosen, place, runId);
            asked++;
            if (reply.isPresent()) {
                skippedInARow = 0;
                counter.fetched++;
                if (raw.insert(place.qid(), hashes.get(place.qid()), place.revisionId(), model, promptVersion,
                        reply.get(), Instant.now(), runId)) {
                    counter.rawInserted++;
                }
            } else {
                counter.skipped++;
                skippedInARow++;
                if (counter.skipped * 100 > allPlaces * MAX_SKIPPED_PERCENT) {
                    throw new IllegalStateException("gave up: %d of %d places got no answer, more than %d%%"
                            .formatted(counter.skipped, allPlaces, MAX_SKIPPED_PERCENT));
                }
                if (skippedInARow == MAX_SKIPPED_IN_A_ROW) {
                    throw new IllegalStateException("gave up: %d places in a row got no answer"
                            .formatted(MAX_SKIPPED_IN_A_ROW));
                }
            }
            if (asked % PROGRESS_EVERY == 0) {
                log.info("Run {}: asked {} of {} places, {} skipped", runId, asked, places.size(), counter.skipped);
            }
        }
    }

    /** @return the reply, or empty if none came in all the attempts */
    private Optional<String> replyFor(StoryPicker chosen, StoryTarget place, long runId) {
        for (int attempt = 1; ; attempt++) {
            try {
                return Optional.of(chosen.ask(place));
            } catch (StoryPicker.NoAnswerException e) {
                if (attempt >= props.maxAttempts()) {
                    log.warn("Run {}: skipped {} after {} attempts: {}", runId, place.qid(), attempt, e.getMessage());
                    return Optional.empty();
                }
                pause(attempt);
            }
        }
    }

    /** Longer after each attempt, to give an overloaded service time. */
    private void pause(int attempt) {
        try {
            Thread.sleep(pauseMs(props.retryDelayMs(), attempt));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to ask again", e);
        }
    }

    /** @param attempt the one that just got no answer, counted from 1 */
    static long pauseMs(long retryDelayMs, int attempt) {
        // Both factors are limited first, so that the product cannot overflow.
        return Math.min(Math.min(retryDelayMs, MAX_PAUSE_MS) * (1L << Math.min(attempt, 20)), MAX_PAUSE_MS);
    }

    /** What follows from the stored answers, in the order of the places. A place without one is in none of the parts. */
    private static Derived derive(List<StoryTarget> places, Map<String, String> answers, String model,
            int promptVersion) {
        List<StoryHook> hooks = new ArrayList<>();
        Map<String, String> rejected = new LinkedHashMap<>();
        int none = 0;
        for (StoryTarget place : places) {
            String qid = place.qid();
            String answer = answers.get(qid);
            if (answer == null) {
                continue;
            }
            switch (AnswerCheck.check(answer, place.sentences().size())) {
                case StoryAnswer.Hook hook -> hooks.add(new StoryHook(qid, place.sentences().get(hook.sentenceNo() - 1),
                        hook.sentenceNo(), place.revisionId(), place.sourceUrl(), model, promptVersion));
                case StoryAnswer.None ignored -> none++;
                case StoryAnswer.Rejected bad -> rejected.put(qid, bad.reason());
            }
        }
        return new Derived(hooks, none, rejected);
    }

    private void recordRejections(Derived derived, long runId, Counter counter) {
        derived.rejected().forEach((qid, reason) -> {
            rejections.recordRejection(runId, RejectionSource.STORY, qid, reason);
            counter.rejected++;
        });
    }

    /** @param rejected QID to reason */
    private record Derived(List<StoryHook> hooks, int none, Map<String, String> rejected) {}

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int fetched;
        int rawInserted;
        int enriched;
        int rejected;
        int skipped;

        RunCounts snapshot() {
            return new RunCounts(discovered, fetched, rawInserted, 0, rejected, skipped, 0, 0, enriched);
        }
    }
}

package com.curiosityengine.pipeline.story;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Writes the history hooks ({@code staging.story_hook}). */
@Repository
class StagedStoryRepository {

    /** The sentences are Wikipedia's. */
    private static final String LICENSE = "CC-BY-SA-4.0";

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    StagedStoryRepository(PlatformTransactionManager txManager, JdbcClient jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    int count() {
        return jdbc.sql("select count(*) from staging.story_hook").query(Integer.class).single();
    }

    /**
     * Makes staging hold exactly these hooks, or changes nothing if any part fails. A hook that is the same keeps its
     * {@code source_run_id} and {@code updated_at}.
     */
    void replace(List<StoryHook> hooks, long runId) {
        String[] qids = hooks.stream().map(StoryHook::qid).toArray(String[]::new);
        tx.executeWithoutResult(status -> {
            jdbc.sql("delete from staging.story_hook where qid <> all(cast(:qids as text[]))")
                    .param("qids", qids)
                    .update();
            hooks.forEach(hook -> upsert(hook, runId));
        });
    }

    private void upsert(StoryHook hook, long runId) {
        jdbc.sql("""
                insert into staging.story_hook (qid, sentence, sentence_no, revision_id, source_url, license, model,
                                                prompt_version, source_run_id, updated_at)
                values (:qid, :sentence, :sentenceNo, :revision, :url, :license, :model, :version, :runId, now())
                on conflict (qid) do update set
                    sentence = excluded.sentence, sentence_no = excluded.sentence_no,
                    revision_id = excluded.revision_id, source_url = excluded.source_url, model = excluded.model,
                    prompt_version = excluded.prompt_version, source_run_id = excluded.source_run_id,
                    updated_at = now()
                where (story_hook.sentence, story_hook.sentence_no, story_hook.revision_id, story_hook.source_url,
                       story_hook.model, story_hook.prompt_version)
                      is distinct from
                      (excluded.sentence, excluded.sentence_no, excluded.revision_id, excluded.source_url,
                       excluded.model, excluded.prompt_version)""")
                .param("qid", hook.qid())
                .param("sentence", hook.sentence())
                .param("sentenceNo", hook.sentenceNo())
                .param("revision", hook.revisionId())
                .param("url", hook.sourceUrl())
                .param("license", LICENSE)
                .param("model", hook.model())
                .param("version", hook.promptVersion())
                .param("runId", runId)
                .update();
    }
}

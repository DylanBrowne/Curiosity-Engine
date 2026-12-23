package com.curiosityengine.pipeline.raw;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** Append-only store of the story picker's replies ({@code raw.story_answer}). */
@Repository
public class RawStoryRepository {

    private final JdbcClient jdbc;

    private final ObjectMapper mapper;

    public RawStoryRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * Stores one reply. It is committed at once, so that a run that stops later keeps it. If the question has a stored
     * reply already, that one stays.
     *
     * <p>A reply that cannot be kept as JSON is stored as a JSON string: text that is not JSON or is nested too deeply,
     * and also JSON that {@code jsonb} does not take, with U+0000 or half a surrogate pair in it. A U+0000 character
     * itself fits in no column and is replaced.
     *
     * @return true if a new row was inserted
     */
    public boolean insert(String qid, String inputSha256, long revisionId, String model, int promptVersion,
            String reply, Instant answeredAt, long runId) {
        boolean json = isJson(reply);
        // JSON holds no U+0000 character, so only a reply that is stored as a string is ever changed.
        String text = reply.replace('\u0000', '\uFFFD');
        String value = json ? "cast(:reply as jsonb)" : "to_jsonb(cast(:reply as text))";
        int inserted = jdbc.sql("""
                insert into raw.story_answer (qid, input_sha256, revision_id, model, prompt_version, answer,
                                              answered_at, run_id)
                values (:qid, :sha, :revision, :model, :version, %s, :answeredAt, :runId)
                on conflict (qid, input_sha256, model, prompt_version) do nothing""".formatted(value))
                .param("qid", qid)
                .param("sha", inputSha256)
                .param("revision", revisionId)
                .param("model", model)
                .param("version", promptVersion)
                .param("reply", text)
                .param("answeredAt", Timestamp.from(answeredAt))
                .param("runId", runId)
                .update();
        return inserted == 1;
    }

    /**
     * Whether the reply, as it came, can be stored as JSON. Jackson is asked first: it stops at a nesting depth that
     * Postgres would fail at. Postgres is asked too, because it refuses some valid JSON.
     */
    private boolean isJson(String reply) {
        try {
            mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(reply);
        } catch (JacksonException notJson) {
            return false;
        }
        return jdbc.sql("select pg_input_is_valid(cast(:reply as text), 'jsonb')")
                .param("reply", reply)
                .query(Boolean.class)
                .single();
    }

    /**
     * The stored replies to these questions from this model and prompt version.
     *
     * @param inputSha256ByQid what each place is shown as now
     * @return QID to the reply as JSON text; places without a stored reply are left out
     */
    public Map<String, String> answers(Map<String, String> inputSha256ByQid, String model, int promptVersion) {
        String[] qids = inputSha256ByQid.keySet().toArray(String[]::new);
        String[] hashes = new String[qids.length];
        for (int i = 0; i < qids.length; i++) {
            hashes[i] = inputSha256ByQid.get(qids[i]);
        }
        Map<String, String> answers = new HashMap<>();
        jdbc.sql("""
                select qid, answer::text as answer
                from raw.story_answer
                where model = :model and prompt_version = :version
                  and (qid, input_sha256) in (select * from unnest(cast(:qids as text[]), cast(:hashes as text[])))""")
                .param("model", model)
                .param("version", promptVersion)
                .param("qids", qids)
                .param("hashes", hashes)
                .query((rs, n) -> answers.put(rs.getString("qid"), rs.getString("answer")))
                .list();
        return answers;
    }
}

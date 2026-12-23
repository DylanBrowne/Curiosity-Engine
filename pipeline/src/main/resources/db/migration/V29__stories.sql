-- History hooks: the one sentence of a Wikipedia summary that would make someone want to see the place.

-- Every reply of the picker, a language model, valid or not. It is append-only, and a question that has a row is not
-- asked again.
create table raw.story_answer (
    id             bigserial primary key,
    qid            text        not null,
    input_sha256   text        not null,  -- of what the picker was shown: label, description and sentences
    revision_id    bigint      not null,  -- the revision of the summary when we asked
    model          text        not null,
    prompt_version int         not null,
    answer         jsonb       not null,  -- the reply; one that jsonb refuses is kept as a JSON string
    answered_at    timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id),
    constraint story_answer_question_key unique (qid, input_sha256, model, prompt_version)
);

comment on table raw.story_answer is
    'Replies of the story picker, a language model. The other raw tables hold source data and say where it is from '
    'and under which license. A reply is not source data: it should be a sentence number and no text of the source. '
    'So this table has no source_url and no license.';

-- The hooks that follow from the current places and the current picker's answers. pick-stories replaces them all.
create table staging.story_hook (
    qid            text        primary key,
    sentence       text        not null,  -- word for word from the summary
    sentence_no    int         not null constraint story_hook_sentence_no_check check (sentence_no >= 1),
    revision_id    bigint      not null,  -- of the summary that the place has now
    source_url     text        not null,
    license        text        not null constraint story_hook_license_check check (license = 'CC-BY-SA-4.0'),
    model          text        not null,
    prompt_version int         not null,
    source_run_id  bigint      not null references ops.pipeline_runs (id),
    updated_at     timestamptz not null default now()
);

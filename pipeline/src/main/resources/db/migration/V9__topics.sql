-- Items that places link to (architects, styles, ...): staged without geography.
create table staging.topic (
    qid                text primary key,
    label              text not null,
    label_lang         text not null,
    description        text,
    instance_of        text[] not null,
    wikipedia_en_title text,
    source_run_id      bigint not null references ops.pipeline_runs (id),
    updated_at         timestamptz not null default now()
);

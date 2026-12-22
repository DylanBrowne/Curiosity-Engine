-- M3 enrichment staging: one row per item (QID), re-derived from raw on every enrich run.
create table staging.wikipedia_summary (
    qid           text primary key,
    title         text        not null,
    page_id       bigint      not null,
    revision_id   bigint      not null,
    extract       text        not null,
    source_url    text        not null,
    license       text        not null,
    source_run_id bigint      not null references ops.pipeline_runs (id),
    updated_at    timestamptz not null default now()
);

create table staging.item_image (
    qid                  text primary key,
    file_name            text        not null,
    thumb_url            text        not null,
    original_url         text        not null,
    description_url      text        not null,
    license_code         text        not null,
    license_name         text        not null,
    license_url          text,
    attribution_required boolean     not null,
    artist               text,
    credit               text,
    source_run_id        bigint      not null references ops.pipeline_runs (id),
    updated_at           timestamptz not null default now()
);

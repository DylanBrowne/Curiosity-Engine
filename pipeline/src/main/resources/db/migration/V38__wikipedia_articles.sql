-- Full Wikipedia articles (ADR 0013), for places whose introduction says too little. Whoever writes hooks reads them, and
-- build-graph looks in them for the words a hook rests on. They are not published, so nothing here is granted to the API.

-- One row per article as received, like raw.wikipedia_page, which holds the introductions.
create table raw.wikipedia_article (
    id             bigserial primary key,
    title          text        not null,  -- the title as requested (from the Wikidata sitelink)
    payload        jsonb       not null,
    payload_sha256 text        not null,
    lastrevid      bigint generated always as ((payload ->> 'lastrevid')::bigint) stored,
    source_url     text        not null,
    license        text        not null default 'CC-BY-SA-4.0',
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id),
    unique (title, payload_sha256)
);
create index wikipedia_article_title_rev_idx on raw.wikipedia_article (title, lastrevid);

-- One row per place that needs its article now. Title, address and license are those of staging.wikipedia_summary.
create table staging.wikipedia_article (
    qid           text primary key,
    revision_id   bigint      not null,
    full_text     text        not null,
    source_run_id bigint      not null references ops.pipeline_runs (id),
    updated_at    timestamptz not null default now()
);

comment on column staging.wikipedia_article.full_text is 'The whole article as plain text, introduction included.';

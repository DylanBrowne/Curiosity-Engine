-- Append-only raw stores for M3 enrichment: one row per Wikipedia page / Commons file as received.

create table raw.wikipedia_page (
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
create index wikipedia_page_title_rev_idx on raw.wikipedia_page (title, lastrevid);

create table raw.commons_file (
    id             bigserial primary key,
    file_name      text        not null,  -- P18 value, without the "File:" prefix
    payload        jsonb       not null,
    payload_sha256 text        not null,
    lastrevid      bigint generated always as ((payload ->> 'lastrevid')::bigint) stored,
    source_url     text        not null,
    license        text,                  -- extmetadata License code as reported; null if absent
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id),
    unique (file_name, payload_sha256)
);
create index commons_file_name_idx on raw.commons_file (file_name);

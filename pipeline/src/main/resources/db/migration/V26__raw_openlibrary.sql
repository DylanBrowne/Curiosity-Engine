-- Raw Open Library search replies: every state of each list of works we fetched, by place subject or by
-- author.
-- license 'none-named' means that the source names no license: the Internet Archive says only that it
-- asserts no new rights. We ask only for the fields we use (work and author keys, titles,
-- authors, years, edition counts), never for descriptions or covers.
-- key is what we asked for: "subject:<subject key>" or "author:<author ID>".
-- payload_sha256 is taken with object fields sorted. It is not unique: a reply that changes and changes
-- back gets a row again.
-- Open Library gives no revision number for a list: lastrevid stays null, and exists so that the shared
-- "latest row" rule works.

create table raw.openlibrary_result (
    id             bigserial primary key,
    key            text        not null,
    payload        jsonb       not null,
    payload_sha256 text        not null,
    lastrevid      bigint,
    source_url     text        not null,
    license        text        not null check (license = 'none-named'),
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id)
);
create index openlibrary_result_key_idx on raw.openlibrary_result (key);

-- RAW: Wikidata entities exactly as received. Append-only: when an item changes upstream, a new row
-- is added and the old one kept, so history is preserved and staging can always be rebuilt from raw.
-- unique(qid, payload_sha256) makes re-runs idempotent: an unchanged payload is not inserted twice.
create table raw.wikidata_entity (
    id             bigserial   primary key,
    qid            text        not null,
    region_code    text        not null,
    payload        jsonb       not null,
    payload_sha256 text        not null,
    source_url     text        not null,
    license        text        not null default 'CC0-1.0',
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id),
    unique (qid, payload_sha256)
);

create index wikidata_entity_qid_fetched_idx on raw.wikidata_entity (qid, fetched_at desc);

-- STAGING: one cleaned, typed row per place (latest version wins).
create table staging.place (
    qid                text             primary key,
    region_code        text             not null,
    label              text             not null,
    label_lang         text             not null,
    description        text,
    latitude           double precision not null check (latitude between -90 and 90),
    longitude          double precision not null check (longitude between -180 and 180),
    instance_of        text[]           not null,
    wikipedia_en_title text,
    osm_relation_id    text,
    source_run_id      bigint           not null references ops.pipeline_runs (id),
    updated_at         timestamptz      not null default now()
);

create index place_region_idx on staging.place (region_code);

-- Entities that failed staging rules, per run, with the reason. Lets us measure data quality over time.
create table ops.rejected_record (
    run_id bigint not null references ops.pipeline_runs (id),
    qid    text   not null,
    reason text   not null,
    primary key (run_id, qid)
);

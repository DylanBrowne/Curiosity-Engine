-- The curated graph: what readers (API, apps) query. Rebuilt in full from staging by the
-- build-graph job; nothing here is edited by hand.
create schema curated;

create table curated.item (
    qid                text   primary key,
    kind               text   not null check (kind in ('place', 'topic')),
    label              text   not null,
    description        text,
    geog               geography(Point, 4326),
    wikipedia_en_title text,
    license            text   not null,
    source_run_id      bigint not null references ops.pipeline_runs (id),
    -- places have a location, topics never do
    check ((kind = 'place') = (geog is not null))
);

create index item_geog_idx on curated.item using gist (geog);

create table curated.edge (
    src_qid    text not null references curated.item (qid),
    dst_qid    text not null references curated.item (qid),
    edge_type  text not null,
    property   text,             -- Wikidata property; null for 'nearby'
    distance_m double precision, -- set only for 'nearby'
    primary key (src_qid, dst_qid, edge_type),
    check (src_qid <> dst_qid)
);

-- Reverse traversal: "what did this architect design".
create index edge_dst_idx on curated.edge (dst_qid);

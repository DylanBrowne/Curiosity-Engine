-- OpenStreetMap data for our places: the features, which place each belongs to, and what disagrees with Wikidata.
-- Everything here is from OpenStreetMap or computed with it, so it is under the ODbL and every row says so.
-- It stays in tables of its own, joined by QID only when read: one OSM value in a Wikidata-sourced table
-- would put that whole table under the ODbL (ADR 0004).

create table staging.osm_feature (
    feature_id       text        primary key check (feature_id ~ '^[nwr][1-9][0-9]*$'),
    osm_type         text        not null check (osm_type in ('node', 'way', 'relation')),
    osm_id           bigint      not null,
    version          int         not null,
    name             text,
    geom             geometry(Geometry, 4326) check (geom is null or ST_IsValid(geom)),
    opening_hours    text,
    website          text        check (website ~* '^https?://'),
    wheelchair       text        check (wheelchair in ('yes', 'no', 'limited', 'designated')),
    addr_housenumber text,
    addr_street      text,
    addr_unit        text,
    addr_city        text,
    addr_state       text,
    addr_postcode    text,
    extract_id       bigint      not null references raw.osm_extract (id),  -- where this content first appeared
    license          text        not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    source_run_id    bigint      not null references ops.pipeline_runs (id),
    updated_at       timestamptz not null default now()
);

-- The snapshot each region's staging rows were last written from.
create table staging.osm_extract (
    region_code   text   primary key,
    extract_id    bigint not null references raw.osm_extract (id),
    license       text   not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    source_run_id bigint not null references ops.pipeline_runs (id)
);

create table staging.osm_link (
    qid              text        not null references staging.place (qid) on delete cascade,
    feature_id       text        not null references staging.osm_feature (feature_id),
    found_by         text[]      not null
        check (cardinality(found_by) > 0 and found_by <@ array['wikidata_claim', 'osm_tag']),
    is_main          boolean     not null,
    -- Null if there was nothing to measure. An invalid outline is measured but not stored, so this can be set
    -- although the feature's geom is null.
    distance_m       double precision,
    held_back_reason text        check (held_back_reason in ('id_disagreement', 'too_far')),
    license          text        not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    source_run_id    bigint      not null references ops.pipeline_runs (id),
    updated_at       timestamptz not null default now(),
    primary key (qid, feature_id),
    check (not (is_main and held_back_reason is not null)),
    -- One main feature per place, checked at commit. When the main feature changes, one write marks the new link
    -- and unmarks the old one, and in between both can be marked. A partial unique index would reject that,
    -- and it cannot be deferred. An exclusion constraint can.
    constraint osm_link_one_main exclude (qid with =) where (is_main) deferrable initially deferred
);
-- Deleting a feature has to find its links, both in our own query and for the foreign key.
create index osm_link_feature_idx on staging.osm_link (feature_id);

-- What a run found to disagree, for a person to check. No foreign key to the place or the feature:
-- the record must outlive both.
create table ops.osm_finding (
    run_id     bigint not null references ops.pipeline_runs (id),
    qid        text   not null,
    feature_id text   not null check (feature_id ~ '^[nwr][1-9][0-9]*$'),
    kind       text   not null check (kind in ('id_disagreement', 'too_far', 'point_outside_outline',
                                               'different_feature', 'claim_not_found')),
    detail     text   not null,
    license    text   not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    primary key (run_id, qid, feature_id, kind)
);

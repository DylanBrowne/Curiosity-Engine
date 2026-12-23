-- M3b curated OpenStreetMap layer: rebuilt by build-graph from the staging osm_* tables, for curated places only.
-- Links that are held back stay in staging, so everything here may be shown.
-- It is all under the ODbL and every row says so. No other curated table takes a value from it: readers join it
-- by QID (ADR 0004).

create table curated.osm_feature (
    feature_id       text   primary key check (feature_id ~ '^[nwr][1-9][0-9]*$'),
    osm_type         text   not null check (osm_type in ('node', 'way', 'relation')),
    osm_id           bigint not null,
    osm_url          text   not null check (osm_url like 'https://www.openstreetmap.org/%'),
    version          int    not null,
    name             text,
    geom             geometry(Geometry, 4326) check (geom is null or ST_IsValid(geom)),
    opening_hours    text,
    website          text   check (website ~* '^https?://'),
    wheelchair       text   check (wheelchair in ('yes', 'no', 'limited', 'designated')),
    addr_housenumber text,
    addr_street      text,
    addr_unit        text,
    addr_city        text,
    addr_state       text,
    addr_postcode    text,
    -- Where this content first appeared, so it can be older than the region's row in curated.osm_extract.
    extract_id       bigint not null references raw.osm_extract (id),
    license          text   not null default 'ODbL-1.0' check (license = 'ODbL-1.0')
);

create table curated.osm_link (
    qid        text    not null references curated.item (qid),
    feature_id text    not null references curated.osm_feature (feature_id),
    found_by   text[]  not null
        check (cardinality(found_by) > 0 and found_by <@ array['wikidata_claim', 'osm_tag']),
    is_main    boolean not null,
    distance_m double precision,  -- as in staging: can be set although the feature's geom is null
    license    text    not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    primary key (qid, feature_id)
);
-- One main feature per place. Staging needs a deferred constraint for this, because there the main feature can move
-- from one link to another within one write. The build deletes every link and inserts them again, so nothing moves
-- here and a plain unique index is enough.
create unique index osm_link_one_main on curated.osm_link (qid) where is_main;
-- Deleting a feature has to find its links, for the foreign key.
create index osm_link_feature_idx on curated.osm_link (feature_id);

-- The snapshot each region's OpenStreetMap data was last read from.
create table curated.osm_extract (
    region_code text        primary key,
    extract_id  bigint      not null references raw.osm_extract (id),
    source_url  text        not null,  -- the dated URL, which names one file
    snapshot_at timestamptz not null,
    license     text        not null default 'ODbL-1.0' check (license = 'ODbL-1.0')
);

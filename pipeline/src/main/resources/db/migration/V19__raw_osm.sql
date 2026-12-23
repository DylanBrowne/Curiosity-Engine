-- Raw OpenStreetMap data: the extract files used and every state of each feature read from them.
-- The content is under the ODbL, so every row says so and only osm_* tables may hold it.
-- payload_sha256 is not unique: a feature that changes and changes back gets a row again. An OSM version
-- does not move when only the outline does, so a row is added when the content differs from the latest one.

create table raw.osm_extract (
    id          bigserial primary key,
    region_code text        not null,
    source_url  text        not null,  -- the dated URL, which names one file
    md5         text        not null,
    snapshot_at timestamptz not null,
    license     text        not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    fetched_at  timestamptz not null,
    run_id      bigint      not null references ops.pipeline_runs (id),
    unique (region_code, source_url, md5)
);

create table raw.osm_feature (
    id             bigserial primary key,
    feature_id     text        not null check (feature_id ~ '^[nwr][1-9][0-9]*$'),
    payload        jsonb       not null,  -- GeoJSON feature: tags, version, geometry (or null)
    payload_sha256 text        not null,
    lastrevid      bigint      not null
        generated always as ((payload -> 'properties' ->> '@version')::bigint) stored,
    extract_id     bigint      not null references raw.osm_extract (id),
    source_url     text        not null,
    license        text        not null default 'ODbL-1.0' check (license = 'ODbL-1.0'),
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id)
);
create index osm_feature_id_rev_idx on raw.osm_feature (feature_id, lastrevid);

-- Raw MusicBrainz records: every state of each venue and release we fetched. The content taken is
-- core data, under CC0.
-- payload_sha256 is taken with object fields sorted, because the service returns them in another order on
-- every request. It is not unique: a record that changes and changes back gets a row again.
-- key is the ID we asked for. After MusicBrainz merges two records, the payload carries another one.
-- MusicBrainz has no revision number: lastrevid stays null, and exists so that the shared "latest row"
-- rule works.

create table raw.musicbrainz_venue (
    id             bigserial primary key,
    key            text        not null,
    payload        jsonb       not null,
    payload_sha256 text        not null,
    lastrevid      bigint,
    source_url     text        not null,
    license        text        not null check (license = 'CC0-1.0'),
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id)
);
create index musicbrainz_venue_key_idx on raw.musicbrainz_venue (key);

create table raw.musicbrainz_release (
    id             bigserial primary key,
    key            text        not null,
    payload        jsonb       not null,
    payload_sha256 text        not null,
    lastrevid      bigint,
    source_url     text        not null,
    license        text        not null check (license = 'CC0-1.0'),
    fetched_at     timestamptz not null,
    run_id         bigint      not null references ops.pipeline_runs (id)
);
create index musicbrainz_release_key_idx on raw.musicbrainz_release (key);

-- M3c curated music and main hooks: rebuilt by build-graph, for curated places only. The music tables come from
-- staging.music_moment and staging.venue_end, and hold MusicBrainz core data under CC0.
-- The build also links a place to the artists of its moments, in curated.edge with the type 'recorded_here'. Such an
-- edge comes from no Wikidata property and has no distance, so both columns are null (ADR 0006).

create table curated.music_moment (
    qid           text not null references curated.item (qid),
    position      int  not null
        constraint music_moment_position_in_range check (position between 1 and 3),
    kind          text not null
        constraint music_moment_kind_known check (kind in ('release', 'session', 'event')),
    -- The one artist who counts. A joint credit is only in the text.
    artist_name   text,
    artist_mbid   text,
    -- Null also if staging has an item that is not in the graph: a reader must never follow a link to nothing.
    artist_qid    text references curated.item (qid),
    title         text,
    happened_on   date,  -- only if the record names one single day
    happened_year int,   -- the first year of a range; the last is only in the text
    text          text not null,
    source_url    text not null,
    license       text not null
        constraint music_moment_license_cc0 check (license = 'CC0-1.0'),
    primary key (qid, position),
    constraint music_moment_session_has_artist_and_year
        check (kind <> 'session' or (artist_name is not null and happened_year is not null)),
    constraint music_moment_release_or_event_has_title
        check (kind = 'session' or title is not null),
    constraint music_moment_artist_qid_needs_mbid
        check (artist_qid is null or artist_mbid is not null)
);

create table curated.venue_end (
    qid        text primary key references curated.item (qid),
    ended_on   text not null,  -- a year, a month or a day, as exact as MusicBrainz knows it
    source_url text not null,
    license    text not null
        constraint venue_end_license_cc0 check (license = 'CC0-1.0')
);

-- The one sentence an app shows first. The primary key allows a place only one. Most places have none.
-- Source and license are those of the sentence, so they depend on where it came from.
create table curated.place_hook (
    qid        text primary key references curated.item (qid),
    kind       text not null
        constraint place_hook_kind_known check (kind in ('music', 'history')),
    text       text not null,
    source_url text not null,
    license    text not null,
    constraint place_hook_license_of_kind
        check (license = case kind when 'music' then 'CC0-1.0' when 'history' then 'CC-BY-SA-4.0' end)
);

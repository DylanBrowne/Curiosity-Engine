-- What MusicBrainz says about our places: the few moments chosen for each, best first, and when a venue closed.
-- Rows are owned by their place, like staging.place_link: deleting a place removes them.
-- The content is MusicBrainz core data, under CC0.

create table staging.music_moment (
    qid           text        not null references staging.place (qid) on delete cascade,
    position      int         not null check (position between 1 and 3),
    kind          text        not null check (kind in ('release', 'session', 'event')),
    -- The one artist who counts. A joint credit is only in the text.
    artist_name   text,
    artist_mbid   text,
    artist_qid    text,        -- null if Wikidata has no item for the artist, or several
    title         text,
    happened_on   date,        -- only if the record names one single day
    happened_year int,         -- the first year of a range; the last is only in the text
    text          text        not null,
    source_url    text        not null,
    license       text        not null default 'CC0-1.0' check (license = 'CC0-1.0'),
    source_run_id bigint      not null references ops.pipeline_runs (id),
    updated_at    timestamptz not null default now(),
    primary key (qid, position),
    constraint music_moment_session_has_artist_and_year
        check (kind <> 'session' or (artist_name is not null and happened_year is not null)),
    constraint music_moment_release_or_event_has_title
        check (kind = 'session' or title is not null),
    constraint music_moment_artist_qid_needs_mbid
        check (artist_qid is null or artist_mbid is not null)
);

create table staging.venue_end (
    qid           text        primary key references staging.place (qid) on delete cascade,
    ended_on      text        not null,  -- a year, a month or a day, as exact as MusicBrainz knows it
    source_url    text        not null,
    license       text        not null default 'CC0-1.0' check (license = 'CC0-1.0'),
    source_run_id bigint      not null references ops.pipeline_runs (id),
    updated_at    timestamptz not null default now()
);

-- The one rule for which topics count: those that a current place links to, through a Wikidata property or as the
-- artist of a music moment. The graph build and the enrichment job both read it, so they cannot disagree.
-- A target can itself be a current place. Each reader handles that, because there the place wins.
create view staging.current_topic_link as
select l.src_qid, l.dst_qid
from (select src_qid, dst_qid from staging.place_link
      union
      select qid, artist_qid from staging.music_moment where artist_qid is not null) l
join staging.place p on p.qid = l.src_qid
where p.retired_at is null;

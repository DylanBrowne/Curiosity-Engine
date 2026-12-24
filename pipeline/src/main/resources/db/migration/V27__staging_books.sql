-- The few books chosen for each town and each person, from Open Library.
-- Only facts are kept (title, authors, year), with a link to the book's page. Open Library names no license for them,
-- and license says so.

create table staging.book (
    work_key           text        primary key,  -- a work, meaning a book whatever its editions
    title              text        not null,
    authors            text[]      not null check (cardinality(authors) > 0),
    first_publish_year int,
    source_url         text        not null,
    license            text        not null default 'none-named' check (license = 'none-named'),
    source_run_id      bigint      not null references ops.pipeline_runs (id),
    updated_at         timestamptz not null default now()
);

-- Which books belong to which item, best first. Source and license are those of the book.
-- qid has no foreign key: it is a place (about_place) or a topic (written_by), and those are in two tables. So nothing
-- removes these rows with their item: enrich-books does. It does so in a run of the item's region, or in a run of any
-- region if the item belongs to none any more.
create table staging.book_link (
    qid      text not null,
    work_key text not null references staging.book (work_key),
    relation text not null check (relation in ('about_place', 'written_by')),
    position int  not null check (position between 1 and 5),
    primary key (qid, work_key)
);
-- Deleting a book has to find its links, both in our own query and for the foreign key.
create index book_link_work_idx on staging.book_link (work_key);

-- The comment in V22 calls P3847 the Songkick venue, which is wrong. An applied migration must not be edited, because
-- Flyway compares checksums, so the right meaning is recorded here.
comment on table staging.place_external_id is
    'IDs that Wikidata gives a place in other catalogs: MusicBrainz place (P1004), MusicBrainz area (P982) and '
    'Open Library subject (P3847), for example place:seattle_(wash.)';

-- M3c curated books: rebuilt by build-graph from staging.book and staging.book_link, for curated items only.
-- Only facts are kept, with a link to the book's page. Open Library names no license for them, and license says so.
-- Books make no edges and are never a place's main hook.

create table curated.book (
    work_key           text   primary key,  -- a work, meaning a book whatever its editions
    title              text   not null,
    authors            text[] not null
        constraint book_has_an_author check (cardinality(authors) > 0),
    first_publish_year int,
    source_url         text   not null,
    license            text   not null
        constraint book_license_none_named check (license = 'none-named')
);

-- Which books belong to which item, best first. Source and license are those of the book.
create table curated.book_link (
    qid      text not null references curated.item (qid),
    work_key text not null references curated.book (work_key),
    -- about_place for a place, written_by for a topic
    relation text not null
        constraint book_link_relation_known check (relation in ('about_place', 'written_by')),
    position int  not null
        constraint book_link_position_in_range check (position between 1 and 5),
    primary key (qid, work_key)
);
-- Which items a book belongs to, and the foreign key's check when a book is deleted.
create index book_link_work_idx on curated.book_link (work_key);

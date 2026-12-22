-- M3 curated enrichment: rebuilt by build-graph from staging.wikipedia_summary / staging.item_image,
-- for curated items only. One row per item; an item without enrichment has no row. Each row carries
-- its own license, separate from curated.item.license (the CC0 Wikidata facts).
create table curated.item_summary (
    qid         text   primary key references curated.item (qid),
    title       text   not null,
    extract     text   not null,
    source_url  text   not null,
    revision_id bigint not null,
    license     text   not null
);

create table curated.item_image (
    qid                  text    primary key references curated.item (qid),
    file_name            text    not null,
    thumb_url            text    not null,
    original_url         text    not null,
    description_url      text    not null,
    license_code         text    not null,
    license_name         text    not null,
    license_url          text,
    attribution_required boolean not null,
    artist               text,
    credit               text
);

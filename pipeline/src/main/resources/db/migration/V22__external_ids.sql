-- IDs that Wikidata gives an item in other catalogs: for places the MusicBrainz place (P1004) and area (P982) and
-- the Songkick venue (P3847), for topics the Open Library record (P648). The music and book jobs look items up by them.
-- Rows are owned by their item, like staging.place_osm_claim: deleting a place or topic removes them, and staging
-- replaces an item's IDs wholesale on every re-derive.
create table staging.place_external_id (
    qid      text not null references staging.place (qid) on delete cascade,
    property text not null,
    value    text not null,
    primary key (qid, property, value)
);

create table staging.topic_external_id (
    qid      text not null references staging.topic (qid) on delete cascade,
    property text not null,
    value    text not null,
    primary key (qid, property, value)
);

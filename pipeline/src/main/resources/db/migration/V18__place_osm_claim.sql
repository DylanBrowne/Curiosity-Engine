-- Every OpenStreetMap ID that Wikidata claims for a place: P402 (relation), P10689 (way) and P11693 (node).
-- Linking needs all of them, and a place can claim several.
-- Rows are owned by their place, like staging.place_link: deleting a place removes them, and staging
-- replaces a place's claims wholesale on every re-derive.
--
-- This drops staging.place.osm_relation_id, which held only one P402 value. Nothing is lost: the column is
-- derived from raw data, which keeps every claim, nothing reads it, and the next ingest fills this table from raw.
create table staging.place_osm_claim (
    qid        text not null references staging.place (qid) on delete cascade,
    feature_id text not null check (feature_id ~ '^[nwr][1-9][0-9]*$'),
    primary key (qid, feature_id)
);

alter table staging.place drop column osm_relation_id;

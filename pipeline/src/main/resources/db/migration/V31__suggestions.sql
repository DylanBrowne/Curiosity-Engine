-- M4 suggestions: the places the app may put forward on its own. Rebuilt by build-graph, for curated places only, with
-- the rules of curiosity.suggestions. Nothing here comes from an osm_* table (ADR 0004).
-- A row is our own decision about a Wikidata ID and copies no content, so it needs no source or license column.

create table curated.suggestion (
    qid text primary key references curated.item (qid)
);

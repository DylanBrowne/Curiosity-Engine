-- M4 API: the list curiosity.suggestions.never, so that readers of the graph know it too. No suggestion and no trail may
-- show these, also not the ones that another rule drops. Rebuilt by build-graph, for items of the graph only, places or
-- topics. Nothing here comes from an osm_* table (ADR 0004).
-- A row is our own decision about a Wikidata ID and copies no content, so it needs no source or license column.

create table curated.suggestion_exception (
    qid text primary key references curated.item (qid)
);

comment on table curated.suggestion_exception is 'No suggestion and no trail may show these items.';

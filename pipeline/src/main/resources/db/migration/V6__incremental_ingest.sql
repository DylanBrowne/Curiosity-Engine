-- Incremental ingest: discovery now returns each item's revision, and only new or changed items are
-- fetched. To compare, we need the stored revision in a queryable column.
--
-- lastrevid is generated from the payload, so it can never disagree with the stored JSON and
-- insert code does not have to write it. Rows fetched before revision info was requested (M1 runs
-- 1-2) have no lastrevid: the column is null and the item counts as "revision unknown".
alter table raw.wikidata_entity
    add column lastrevid bigint generated always as ((payload ->> 'lastrevid')::bigint) stored;

create index wikidata_entity_qid_lastrevid_idx on raw.wikidata_entity (qid, lastrevid);

-- Raw rows and runs can now belong to no region: runs that span regions (graph build) and
-- entities fetched only because another item links to them.
alter table raw.wikidata_entity alter column region_code drop not null;
alter table ops.pipeline_runs alter column region_code drop not null;

-- fetched: QIDs sent to the entity API. retired, topics_staged: filled in by later M2 steps.
-- Null for runs recorded before this migration.
alter table ops.pipeline_runs
    add column fetched int,
    add column retired int,
    add column topics_staged int;

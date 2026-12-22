-- How many enrichment staging rows (Wikipedia summaries and Commons images) an enrich run inserted
-- or actually changed. Ingest runs record 0. Null for runs recorded before this migration and for
-- runs that keep no counts.
alter table ops.pipeline_runs add column enriched int;

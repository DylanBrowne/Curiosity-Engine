-- The same item can be rejected by several sources in one run (e.g. no Wikipedia page and no Commons image).
alter table ops.rejected_record drop constraint rejected_record_pkey;
alter table ops.rejected_record add column source text not null default 'wikidata';
alter table ops.rejected_record add primary key (run_id, source, qid);

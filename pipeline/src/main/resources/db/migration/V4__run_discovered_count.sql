-- How many distinct items discovery found. Without it, a run that found nothing (bad bounds, empty
-- upstream) logs the same 0/0/0/0 as a healthy re-run where nothing changed.
-- Null for runs recorded before this migration.
alter table ops.pipeline_runs add column discovered int;

-- Note on V3's comment ("staging can always be rebuilt from raw"): that only holds for payloads
-- fetched with revision info (lastrevid), added at the same time as this migration. Earlier rows
-- deduplicated on content alone, so a vandalise-then-revert sequence could leave an outdated
-- latest row. V3 is not edited because Flyway checksums applied migrations.

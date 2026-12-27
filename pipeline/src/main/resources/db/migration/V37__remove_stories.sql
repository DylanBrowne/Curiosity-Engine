-- The history sentences that a small model picked (V29, V30) were never published: too few were good (ADR 0007). The
-- written hooks (V36, ADR 0011) replaced them, so the job, its tables and the kind 'history' go. Migrations are not
-- edited, so V29 and V30 still make the tables, and this drops them.

drop table curated.story_hook, staging.story_hook, raw.story_answer;

alter table curated.place_hook
    drop constraint place_hook_kind_known,
    drop constraint place_hook_license_of_kind,
    add constraint place_hook_kind_known check (kind in ('music', 'written')),
    add constraint place_hook_license_of_kind check (license = case kind
        when 'music' then 'CC0-1.0'
        when 'written' then 'CC-BY-SA-4.0'
    end);

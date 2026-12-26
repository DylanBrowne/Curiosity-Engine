-- M4 written hooks (ADR 0011): build-graph publishes them from a file in the repository, for suggested places without a
-- music hook. A hook written from a Wikipedia summary is a changed version of its text, so it has the same license.

alter table curated.place_hook
    drop constraint place_hook_kind_known,
    drop constraint place_hook_license_of_kind,
    add constraint place_hook_kind_known check (kind in ('music', 'history', 'written')),
    add constraint place_hook_license_of_kind check (license = case kind
        when 'music' then 'CC0-1.0'
        when 'history' then 'CC-BY-SA-4.0'
        when 'written' then 'CC-BY-SA-4.0'
    end);

-- For whoever picks a suggestion: one with a hook gives a reason to go (ADR 0009). Filled by build-graph.
alter table curated.suggestion add column has_hook boolean not null default false;

comment on column curated.suggestion.has_hook is 'Whether curated.place_hook has a hook for this place, of any kind.';

-- M4 API: the database user of the API, which may read the curated graph and nothing else.
-- The pipeline's user may do everything. A read-only connection does not change that: read-only mode is only a setting,
-- and any session can switch it off. So a hole in the API must meet a user that has no right to write.
--
-- The role has no password, so nobody can log in as it with one until somebody sets it:
--     alter role curiosity_api password '...';
--
-- A later migration that adds a table for the API must grant it here or in its own file. Nothing is granted on its own.
-- build-graph replaces rows, not tables, so these rights survive every build.

-- A role belongs to the whole database server, not to one database, so it may be there already.
do $$
begin
    if not exists (select from pg_roles where rolname = 'curiosity_api') then
        create role curiosity_api login;
    end if;
end
$$;

grant usage on schema curated to curiosity_api;

grant select on
    curated.item,
    curated.item_summary,
    curated.item_image,
    curated.music_moment,
    curated.book,
    curated.book_link,
    curated.place_hook,
    curated.edge,
    curated.suggestion,
    curated.suggestion_exception,
    curated.osm_link,
    curated.osm_feature,
    curated.osm_extract
to curiosity_api;

-- By default everybody may make temporary tables, which is a way to write. The owner of the database keeps the right.
do $$
begin
    execute format('revoke temporary on database %I from public', current_database());
end
$$;

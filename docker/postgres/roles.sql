-- The database users of the programs (ADR 0010). Run it as a superuser, connected to the pipeline's database.
--   A new database runs it by itself, at its first start (docker-compose.yml).
--   An existing database needs it once, by hand (README). It takes the tables over, and running it again changes nothing.
-- It is one transaction, so if anything fails, nothing has changed.
--
-- Neither user gets a password here, so nobody can log in as one until somebody sets it with \password in psql.

begin;

-- Only Postgres's own tables and functions. The pipeline's user owns the database, so on a later run it could have put
-- something of its own in front of them, and that would run with the rights of a superuser.
set local search_path = pg_catalog, pg_temp;

do $$
begin
    -- Runs the migrations and the jobs.
    if not exists (select from pg_roles where rolname = 'curiosity_pipeline') then
        create role curiosity_pipeline login;
    end if;
    -- Only reads. V35 grants it its tables, and would make it too, but the pipeline's user may not create users.
    if not exists (select from pg_roles where rolname = 'curiosity_api') then
        create role curiosity_api login;
    end if;
end
$$;

-- V5 asks for it, and only a superuser may install it.
create extension if not exists postgis schema public;

-- By default everybody may store large objects, which are data outside every table. V35 takes that away too, but only a
-- superuser can. The grant is for V35: to a user without any right on them, its revoke would be an error and not a warning.
revoke execute on function lo_creat(integer), lo_create(oid), lo_from_bytea(oid, bytea) from public;
grant execute on function lo_creat(integer), lo_create(oid), lo_from_bytea(oid, bytea) to curiosity_pipeline;

-- The pipeline's user owns the database, so it may create the schemas and use temporary tables. Nobody else may.
-- What a superuser made before is moved one by one: Postgres refuses "reassign owned" for its first superuser. Indexes
-- and sequences follow their table. What the migrations make later belongs to the pipeline's user anyway.
do $$
declare
    thing record;
begin
    execute format('revoke temporary on database %I from public', current_database());
    execute format('alter database %I owner to curiosity_pipeline', current_database());

    for thing in
        select nspname as name from pg_namespace where nspname in ('raw', 'staging', 'curated', 'ops')
    loop
        execute format('alter schema %I owner to curiosity_pipeline', thing.name);
    end loop;

    for thing in
        select c.oid::regclass as name
        from pg_class c join pg_namespace n on n.oid = c.relnamespace
        where c.relkind in ('r', 'p', 'v', 'm')
          and (n.nspname in ('raw', 'staging', 'curated', 'ops')
               or n.nspname = 'public' and c.relname = 'flyway_schema_history')
    loop
        -- "alter table" also moves views. A regclass is quoted where it has to be.
        execute format('alter table %s owner to curiosity_pipeline', thing.name);
    end loop;
end
$$;

commit;

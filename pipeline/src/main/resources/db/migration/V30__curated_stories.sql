-- M3c curated history hooks: rebuilt by build-graph from staging.story_hook, for curated places only. A hook is copied
-- only if the configured, reviewed model and prompt version picked it, and its sentence is still part of the place's
-- curated summary.

create table curated.story_hook (
    qid         text   primary key references curated.item (qid),
    sentence    text   not null,  -- word for word from the summary
    source_url  text   not null,
    revision_id bigint not null,  -- as staged: the curated summary can be of a later one that keeps the sentence
    license     text   not null
        constraint story_hook_license_cc_by_sa check (license = 'CC-BY-SA-4.0')
);

-- M4 music hooks: how many Wikipedias and sister sites have a page about a topic, as a measure of how well known an
-- artist is. New rows get it from the parser; this fills the rows that are already there from the raw entities.

alter table staging.topic
    add column sitelinks int not null default 0 constraint topic_sitelinks_not_negative check (sitelinks >= 0);

-- "Latest" is the rule of raw/LatestPayloads: highest revision, then newest fetch, then highest id. Wikidata writes
-- the sitelinks of an item without pages as an empty array, which counts 0.
update staging.topic t
set sitelinks = case
    when jsonb_typeof(latest.sitelinks) = 'object'
        then (select count(*) from jsonb_object_keys(latest.sitelinks))
    else 0
end
from (
    select distinct on (qid) qid, payload -> 'sitelinks' as sitelinks
    from raw.wikidata_entity
    order by qid, lastrevid desc nulls last, fetched_at desc, id desc
) latest
where latest.qid = t.qid;

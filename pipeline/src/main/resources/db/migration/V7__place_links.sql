-- Item-to-item links from a place, for whitelisted Wikidata properties (architect, named after, ...).
-- Rows are owned by their place: deleting or rejecting a place removes its links, and staging
-- replaces a place's links wholesale on every re-derive.
-- dst_qid has no foreign key: the target is often a person, style or topic that is not a place.
create table staging.place_link (
    src_qid  text not null references staging.place (qid) on delete cascade,
    property text not null,
    dst_qid  text not null,
    primary key (src_qid, property, dst_qid)
);

create index place_link_dst_idx on staging.place_link (dst_qid);

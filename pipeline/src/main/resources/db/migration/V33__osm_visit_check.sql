-- M4 name check: whether the visit info of a main link may be shown. A linked feature can be a neighbour or a
-- successor business, so enrich-osm compares the names, and a person decides what the names leave open
-- (docs/m4/osm-name-check.md). The rows that are already there are not checked: visit_check starts as null and
-- show_visit as false, so nothing is shown until the next enrich-osm run. That is the safe direction, because a wrong
-- address is worse than a missing one. Both columns are computed from OpenStreetMap, so they stay in osm_* tables
-- (ADR 0004).

-- Null for a link that is not main, and for a main link whose feature has no visit info.
alter table staging.osm_link
    add column visit_check text
        constraint osm_link_visit_check_known check (visit_check in ('names_fit', 'confirmed', 'to_review',
                                                                     'rejected')),
    add constraint osm_link_checks_main_only check (visit_check is null or is_main);

alter table ops.osm_finding
    drop constraint osm_finding_kind_check,
    add constraint osm_finding_kind_check check (kind in ('id_disagreement', 'too_far', 'point_outside_outline',
                                                          'different_feature', 'claim_not_found', 'name_mismatch'));

alter table curated.osm_link
    add column show_visit boolean not null default false,
    add constraint osm_link_shows_main_only check (is_main or not show_visit);

-- V21 says that everything in the curated OSM tables may be shown. Since the name check that is no longer so for the
-- visit info, and the database itself should say it.
comment on column curated.osm_link.show_visit is
    'Only if true may a reader see the address, website and wheelchair access of the feature; '
    'the rows of curated.osm_feature hold them either way.';

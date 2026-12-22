-- P18 (image): the Commons file name Wikidata names for the item, without the "File:" prefix. Null when none.
alter table staging.place add column image_file text;
alter table staging.topic add column image_file text;

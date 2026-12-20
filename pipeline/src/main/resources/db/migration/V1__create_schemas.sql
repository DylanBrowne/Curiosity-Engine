-- Layered layout: raw (exactly as received) -> staging (cleaned, typed) -> curated (M2).
-- ops holds pipeline bookkeeping: run log, rejected records.
create schema raw;
create schema staging;
create schema ops;

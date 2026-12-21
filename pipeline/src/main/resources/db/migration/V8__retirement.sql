-- Retirement: a place that is no longer discovered in its region stops being current but stays in
-- staging (its latest valid data, just out of scope). last_seen_run_id is the last run that
-- discovered it; retired_at is set when a successful run did not, and cleared when it comes back.
alter table staging.place
    add column last_seen_run_id bigint references ops.pipeline_runs (id),
    add column retired_at timestamptz;

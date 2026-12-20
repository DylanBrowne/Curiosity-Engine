-- One row per job execution. Written at start (RUNNING) and updated at the end, so a crash
-- mid-run leaves a visible RUNNING row instead of no trace at all.
create table ops.pipeline_runs (
    id              bigserial   primary key,
    job_name        text        not null,
    region_code     text        not null,
    status          text        not null check (status in ('RUNNING', 'SUCCEEDED', 'FAILED')),
    started_at      timestamptz not null default now(),
    finished_at     timestamptz,
    raw_inserted    int,
    staged_upserted int,
    rejected        int,
    skipped         int,
    error_message   text
);

create index pipeline_runs_job_started_idx on ops.pipeline_runs (job_name, started_at desc);

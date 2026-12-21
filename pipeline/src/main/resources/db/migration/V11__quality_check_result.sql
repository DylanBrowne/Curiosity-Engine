-- One row per quality check of a build-graph run. Written after the build transaction ends, so the
-- results survive a build that was rolled back because a blocking check failed.
create table ops.quality_check_result (
    run_id     bigint  not null references ops.pipeline_runs (id),
    check_name text    not null,
    severity   text    not null check (severity in ('BLOCKING', 'WARNING', 'INFO')),
    passed     boolean not null,
    detail     text,
    primary key (run_id, check_name)
);

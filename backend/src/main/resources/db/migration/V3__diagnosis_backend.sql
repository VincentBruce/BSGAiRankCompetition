create table diagnosis_runs (
    id varchar(64) not null,
    cluster_id varchar(64) not null,
    task_id varchar(64) not null,
    status varchar(32) not null,
    verdict varchar(16) null,
    summary_json json null,
    started_at datetime(3) null,
    finished_at datetime(3) null,
    created_at datetime(3) not null,
    updated_at datetime(3) not null,
    primary key (id),
    unique key uk_diagnosis_runs_task_id (task_id),
    key idx_diagnosis_runs_cluster_created (cluster_id, created_at),
    constraint chk_diagnosis_runs_status check (
        status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT')
    ),
    constraint chk_diagnosis_runs_verdict check (
        verdict is null or verdict in ('PASS', 'WARN', 'FAIL')
    ),
    constraint chk_diagnosis_runs_verdict_status check (
        (status = 'SUCCEEDED' and verdict is not null)
        or (status <> 'SUCCEEDED' and verdict is null)
    )
);

create table diagnosis_items (
    id varchar(64) not null,
    diagnosis_id varchar(64) not null,
    seq int not null,
    layer varchar(32) not null,
    check_key varchar(64) not null,
    status varchar(16) not null,
    source varchar(32) not null,
    reason_code varchar(64) null,
    evidence_json json null,
    created_at datetime(3) not null,
    primary key (id),
    unique key uk_diagnosis_items_check_key (diagnosis_id, check_key),
    key idx_diagnosis_items_diagnosis_seq (diagnosis_id, seq),
    constraint chk_diagnosis_items_layer check (
        layer in ('KUBERNETES', 'CLICKHOUSE', 'KEEPER', 'PROMETHEUS')
    ),
    constraint chk_diagnosis_items_status check (
        status in ('PASS', 'WARN', 'FAIL')
    ),
    constraint chk_diagnosis_items_source check (
        source in (
            'KUBERNETES',
            'CLICKHOUSE_SQL',
            'CLICKHOUSE_SYSTEM_TABLE',
            'PROMETHEUS',
            'COLLECTION_FAILED',
            'NO_DATA'
        )
    )
);

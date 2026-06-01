create table clusters (
    id varchar(64) not null,
    name varchar(128) not null,
    namespace varchar(128) not null,
    ch_version varchar(64) not null,
    ch_replicas int not null,
    keeper_replicas int not null,
    ch_cpu varchar(32) not null,
    ch_memory varchar(32) not null,
    ch_disk_size varchar(32) not null,
    storage_class varchar(128) null,
    monitoring_enabled boolean not null,
    lifecycle_phase varchar(32) not null,
    created_at datetime(3) not null,
    updated_at datetime(3) not null,
    deleted_at datetime(3) null,
    active_name_guard varchar(96) generated always as (
        case
            when deleted_at is null then 'ACTIVE'
            else concat('DELETED:', id)
        end
    ) stored,
    primary key (id),
    unique key uk_clusters_active_name (namespace, name, active_name_guard),
    constraint chk_clusters_ch_replicas check (ch_replicas in (2, 3)),
    constraint chk_clusters_keeper_replicas check (keeper_replicas = 3),
    constraint chk_clusters_lifecycle_phase check (
        lifecycle_phase in ('CREATING', 'RUNNING', 'DELETING', 'CREATE_FAILED', 'DELETE_FAILED', 'DELETED')
    ),
    constraint chk_clusters_deleted_state check (
        (lifecycle_phase = 'DELETED' and deleted_at is not null)
        or (lifecycle_phase <> 'DELETED' and deleted_at is null)
    )
);

create table cluster_resources (
    id varchar(64) not null,
    cluster_id varchar(64) not null,
    kind varchar(64) not null,
    api_version varchar(128) not null,
    name varchar(128) not null,
    namespace varchar(128) not null,
    component varchar(32) null,
    created_at datetime(3) not null,
    primary key (id),
    key idx_cluster_resources_cluster_id (cluster_id),
    constraint chk_cluster_resources_component check (
        component is null or component in ('clickhouse', 'keeper', 'cluster')
    )
);

create table operation_tasks (
    id varchar(64) not null,
    cluster_id varchar(64) not null,
    type varchar(32) not null,
    status varchar(32) not null,
    failure_reason varchar(1024) null,
    params json not null,
    deadline datetime(3) null,
    started_at datetime(3) null,
    finished_at datetime(3) null,
    created_at datetime(3) not null,
    active_task_guard varchar(96) generated always as (
        case
            when status in ('PENDING', 'RUNNING') then concat('ACTIVE:', cluster_id)
            else concat('ENDED:', id)
        end
    ) stored,
    primary key (id),
    unique key uk_operation_tasks_active_task (active_task_guard),
    key idx_operation_tasks_cluster_id (cluster_id),
    constraint chk_operation_tasks_type check (
        type in ('CREATE', 'DELETE', 'HEALTH_DIAGNOSIS', 'ROLLING_RESTART', 'SCALE_OUT', 'CREDENTIAL_RESET')
    ),
    constraint chk_operation_tasks_status check (
        status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT')
    )
);

create table operation_task_steps (
    id varchar(64) not null,
    task_id varchar(64) not null,
    seq int not null,
    step_code varchar(64) not null,
    name varchar(128) not null,
    status varchar(32) not null,
    failure_reason varchar(1024) null,
    target varchar(256) null,
    result_json json null,
    started_at datetime(3) null,
    finished_at datetime(3) null,
    primary key (id),
    unique key uk_operation_task_steps_task_seq (task_id, seq),
    key idx_operation_task_steps_task_id (task_id),
    constraint chk_operation_task_steps_status check (
        status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT', 'SKIPPED')
    )
);

create table credentials (
    id varchar(64) not null,
    cluster_id varchar(64) not null,
    username varchar(64) not null,
    secret_namespace varchar(128) not null,
    secret_name varchar(128) not null,
    secret_key varchar(64) not null,
    status varchar(32) not null,
    last_viewed_at datetime(3) null,
    last_copied_at datetime(3) null,
    last_reset_at datetime(3) null,
    created_at datetime(3) not null,
    updated_at datetime(3) not null,
    primary key (id),
    unique key uk_credentials_cluster_id (cluster_id),
    constraint chk_credentials_status check (
        status in ('ACTIVE', 'RESETTING', 'OUT_OF_SYNC')
    )
);

create table credential_audit_logs (
    id varchar(64) not null,
    cluster_id varchar(64) not null,
    credential_id varchar(64) null,
    action varchar(32) not null,
    result varchar(32) not null,
    actor varchar(64) not null,
    message varchar(512) null,
    created_at datetime(3) not null,
    primary key (id),
    key idx_credential_audit_logs_cluster_created (cluster_id, created_at),
    constraint chk_credential_audit_logs_action check (
        action in (
            'VIEW',
            'COPY',
            'RESET_REQUESTED',
            'RESET_SUCCEEDED',
            'RESET_FAILED',
            'RESET_OUT_OF_SYNC'
        )
    ),
    constraint chk_credential_audit_logs_result check (
        result in ('SUCCEEDED', 'FAILED')
    )
);

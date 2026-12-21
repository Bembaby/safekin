-- A dedicated migration login owns all objects. safekin_app is a separate runtime login.
create schema identity;
create schema access;
create schema history;
create schema sync;
create schema audit;
revoke all on schema identity, access, history, sync, audit from public;
grant usage on schema identity, access, history, sync, audit to safekin_app;

create table identity.accounts (
    id uuid primary key,
    principal_hash varchar(43) not null unique,
    created_at timestamptz not null,
    disabled_at timestamptz,
    sessions_closed_at timestamptz
);
create table identity.phone_registrations (
    id uuid primary key,
    owner_id uuid not null references identity.accounts(id),
    proof_key text not null unique,
    signing_key text not null unique,
    registered_at timestamptz not null,
    disabled_at timestamptz,
    unique(owner_id, id),
    check (proof_key <> signing_key)
);
create unique index single_primary on identity.phone_registrations(owner_id) where disabled_at is null;
create table identity.browser_devices (
    id uuid primary key,
    owner_id uuid not null references identity.accounts(id),
    proof_key text not null unique,
    wrapping_key text not null unique,
    registered_at timestamptz not null,
    disabled_at timestamptz,
    unique(owner_id, id),
    check (proof_key <> wrapping_key)
);
create index active_browsers on identity.browser_devices(owner_id, registered_at) where disabled_at is null;

create table access.upload_policies (
    owner_id uuid primary key references identity.accounts(id),
    phone_id uuid not null,
    generation uuid not null unique,
    version integer not null check (version > 0),
    zone varchar(60) not null,
    summary_days smallint not null check (summary_days between 0 and 90),
    summary_floor date,
    sample_days smallint not null check (sample_days = 0),
    sample_floor date,
    notice varchar(32) not null,
    changed_at timestamptz not null,
    unique(owner_id, generation),
    foreign key (owner_id, phone_id) references identity.phone_registrations(owner_id, id)
);
create table access.policy_metrics (
    owner_id uuid not null references access.upload_policies(owner_id),
    metric varchar(12) not null check (metric in ('steps','sleep')),
    kind varchar(12) not null check (kind = 'summary'),
    first_day date not null,
    enabled boolean not null,
    primary key (owner_id, metric, kind)
);
create table access.invitations (
    id uuid primary key,
    owner_id uuid not null references access.upload_policies(owner_id),
    digest varchar(43) unique,
    proposed_scopes jsonb not null check (jsonb_array_length(proposed_scopes) between 1 and 2),
    expires_at timestamptz not null,
    grant_expires_at timestamptz not null,
    policy_version integer not null,
    notice varchar(32) not null,
    state varchar(12) not null check (state in ('open','redeemed','cancelled')),
    check ((digest is not null) = (state='open'))
);
create index open_invitations on access.invitations(owner_id, expires_at);
create table access.access_grants (
    id uuid primary key,
    owner_id uuid not null references access.upload_policies(owner_id),
    recipient_id uuid not null references identity.accounts(id),
    version integer not null check (version > 0),
    state varchar(12) not null check (state in ('pending','active','revoked')),
    expires_at timestamptz not null,
    pending_until timestamptz not null,
    notice varchar(32) not null,
    changed_at timestamptz not null,
    check (owner_id <> recipient_id),
    unique (owner_id, id, version),
    unique (owner_id, id, version, recipient_id)
);
create unique index one_relationship on access.access_grants(owner_id,recipient_id) where state <> 'revoked';
create index incoming_relationships on access.access_grants(recipient_id, expires_at) where state <> 'revoked';
create table access.grant_scopes (
    owner_id uuid not null,
    grant_id uuid not null,
    grant_version integer not null,
    metric varchar(12) not null check (metric in ('steps','sleep')),
    kind varchar(12) not null check (kind='summary'),
    first_day date not null,
    last_day date not null check (last_day >= first_day),
    primary key (grant_id, grant_version, metric, kind),
    foreign key (owner_id, grant_id, grant_version)
        references access.access_grants(owner_id,id,version) on delete cascade on update cascade
);
create table access.grant_devices (
    owner_id uuid not null,
    grant_id uuid not null,
    grant_version integer not null,
    recipient_id uuid not null,
    device_id uuid not null,
    approved_at timestamptz,
    primary key (owner_id, grant_id, grant_version, device_id),
    foreign key (owner_id, grant_id, grant_version, recipient_id)
        references access.access_grants(owner_id,id,version,recipient_id) on delete cascade on update cascade,
    foreign key (recipient_id,device_id) references identity.browser_devices(owner_id,id)
);
create index device_bindings on access.grant_devices(recipient_id,device_id);

create table history.daily_records (
    owner_id uuid not null,
    generation uuid not null,
    record_id uuid not null,
    revision integer not null check (revision > 0),
    metric varchar(12) not null check (metric in ('steps','sleep')),
    kind varchar(12) not null check (kind='summary'),
    report_day date not null,
    zone varchar(60) not null,
    operation varchar(12) not null check (operation in ('upsert','delete')),
    format varchar(12) not null check (format='jose-v1'),
    ciphertext varchar(12288),
    signature text not null check (length(signature) between 10 and 18000),
    changed_at timestamptz not null,
    check ((ciphertext is null) = (operation='delete')),
    primary key (owner_id, generation, record_id),
    unique (owner_id, generation, record_id, revision),
    unique (owner_id, generation, metric, kind, report_day),
    foreign key (owner_id,generation) references access.upload_policies(owner_id,generation)
);
create table history.key_envelopes (
    owner_id uuid not null,
    generation uuid not null,
    record_id uuid not null,
    revision integer not null,
    grant_id uuid not null,
    grant_version integer not null,
    device_id uuid not null,
    wrapped_key varchar(3072) not null,
    signature text not null check (length(signature) between 10 and 18000),
    changed_at timestamptz not null,
    primary key (owner_id, generation, record_id, revision, grant_id, grant_version, device_id),
    foreign key (owner_id, generation, record_id, revision)
        references history.daily_records(owner_id,generation,record_id,revision) on delete cascade,
    foreign key (owner_id, grant_id, grant_version, device_id)
        references access.grant_devices(owner_id,grant_id,grant_version,device_id) on delete cascade
);
create index by_grant on history.key_envelopes(owner_id,grant_id,grant_version,device_id);
create table sync.delivery_receipts (
    owner_id uuid not null,
    generation uuid not null,
    delivery_id uuid not null,
    digest varchar(43) not null,
    result jsonb not null,
    expires_at timestamptz not null,
    primary key (owner_id, generation, delivery_id)
);
create index expired_receipts on sync.delivery_receipts(expires_at);
create table audit.audit_events (
    id uuid primary key,
    actor_id uuid not null,
    event varchar(40) not null check (event ~ '^[A-Z_]+$'),
    happened_at timestamptz not null
);
create index audit_expiration on audit.audit_events(happened_at);
grant select, insert, update on all tables in schema identity to safekin_app;
grant select, insert, update, delete on all tables in schema access, history, sync to safekin_app;
grant insert on audit.audit_events to safekin_app;

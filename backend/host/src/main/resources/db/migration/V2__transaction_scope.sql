-- Scope is established with set_config(..., true) on THIS transaction's connection.
-- A missing setting and the empty string left on a pooled connection both deny access.
create function access.ctx(name text) returns uuid language sql stable
    return nullif(current_setting('sk.' || name,true),'')::uuid;
revoke all on function access.ctx(text) from public;
grant execute on function access.ctx(text) to safekin_app;
create function access.housekeeping() returns boolean language sql stable
    return current_setting('sk.maintenance',true)='expire';
revoke all on function access.housekeeping() from public;
grant execute on function access.housekeeping() to safekin_app;

alter table identity.accounts enable row level security;
alter table identity.accounts force row level security;
create policy scoped on identity.accounts to safekin_app
using (principal_hash=current_setting('sk.principal',true))
with check (principal_hash=current_setting('sk.principal',true));

alter table identity.phone_registrations enable row level security;
alter table identity.phone_registrations force row level security;
create policy scoped on identity.phone_registrations to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('owner')))
with check (owner_id in (access.ctx('actor'),access.ctx('owner')));

alter table identity.browser_devices enable row level security;
alter table identity.browser_devices force row level security;
create policy scoped on identity.browser_devices to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('recipient')))
with check (owner_id in (access.ctx('actor'),access.ctx('recipient')));

alter table access.upload_policies enable row level security;
alter table access.upload_policies force row level security;
create policy scoped on access.upload_policies to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('owner')) or access.housekeeping())
with check (owner_id in (access.ctx('actor'),access.ctx('owner')) or access.housekeeping());

alter table access.policy_metrics enable row level security;
alter table access.policy_metrics force row level security;
create policy scoped on access.policy_metrics to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('owner')))
with check (owner_id in (access.ctx('actor'),access.ctx('owner')));

alter table access.invitations enable row level security;
alter table access.invitations force row level security;
create policy scoped on access.invitations to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('owner'))
    or (state='open' and digest=current_setting('sk.invitation',true)))
with check (owner_id in (access.ctx('actor'),access.ctx('owner'))
    or (state='open' and digest=current_setting('sk.invitation',true)));

alter table access.access_grants enable row level security;
alter table access.access_grants force row level security;
create policy scoped on access.access_grants to safekin_app
using (owner_id=access.ctx('actor') or recipient_id=access.ctx('actor') or access.housekeeping())
with check (owner_id=access.ctx('actor') or recipient_id=access.ctx('actor') or access.housekeeping());

alter table access.grant_scopes enable row level security;
alter table access.grant_scopes force row level security;
create policy scoped on access.grant_scopes to safekin_app
using (owner_id in (access.ctx('actor'),access.ctx('owner')))
with check (owner_id in (access.ctx('actor'),access.ctx('owner')));

alter table access.grant_devices enable row level security;
alter table access.grant_devices force row level security;
create policy scoped on access.grant_devices to safekin_app
using (owner_id=access.ctx('actor') or recipient_id=access.ctx('actor'))
with check (owner_id=access.ctx('actor') or recipient_id=access.ctx('actor'));

alter table sync.delivery_receipts enable row level security;
alter table sync.delivery_receipts force row level security;
create policy scoped on sync.delivery_receipts to safekin_app
using (owner_id=access.ctx('actor'))
with check (owner_id=access.ctx('actor'));

alter table history.daily_records enable row level security;
alter table history.daily_records force row level security;
create policy own_records on history.daily_records to safekin_app
    using (owner_id=access.ctx('owner') and owner_id=access.ctx('actor'))
    with check (owner_id=access.ctx('owner') and owner_id=access.ctx('actor'));
create policy permitted_days on history.daily_records for select to safekin_app using (
    owner_id=access.ctx('owner') and generation=access.ctx('generation')
    and access.ctx('actor')=access.ctx('recipient') and access.ctx('grant') is not null
    and kind='summary' and metric=current_setting('sk.metric',true)
    and report_day between nullif(current_setting('sk.first',true),'')::date
        and nullif(current_setting('sk.last',true),'')::date
);
alter table history.key_envelopes enable row level security;
alter table history.key_envelopes force row level security;
create policy own_keys on history.key_envelopes to safekin_app
    using (owner_id=access.ctx('owner') and owner_id=access.ctx('actor'))
    with check (owner_id=access.ctx('owner') and owner_id=access.ctx('actor'));
create policy permitted_keys on history.key_envelopes for select to safekin_app using (
    owner_id=access.ctx('owner') and access.ctx('actor')=access.ctx('recipient')
    and grant_id=access.ctx('grant') and device_id=access.ctx('device')
    and exists (select 1 from history.daily_records d where d.owner_id=key_envelopes.owner_id
        and d.generation=key_envelopes.generation and d.record_id=key_envelopes.record_id
        and d.revision=key_envelopes.revision)
);

-- Allow the application to request fixed retention cleanup without reading, modifying
-- or removing events of its choice. The owner has no interactive application session.
create function audit.prune() returns void language sql security definer
    set search_path=pg_catalog,pg_temp as $$
    delete from audit.audit_events where happened_at < current_timestamp - interval '90 days'
$$;
revoke all on function audit.prune() from public;
grant execute on function audit.prune() to safekin_app;

-- Restrict a recipient's SELECT to the live relationship in addition to the Java decision.
-- A caller that drops an owner, grant, device or time predicate from the query still fails closed.
alter policy permitted_days on history.daily_records to safekin_app using (
    owner_id = access.ctx('owner') and generation = access.ctx('generation')
    and access.ctx('actor') = access.ctx('recipient')
    and kind = 'summary' and metric = current_setting('sk.metric', true)
    and report_day between nullif(current_setting('sk.first', true), '')::date
        and nullif(current_setting('sk.last', true), '')::date
    and exists (
        select 1
        from access.access_grants g
        join access.grant_devices gd on (gd.owner_id, gd.grant_id, gd.grant_version, gd.recipient_id)
            = (g.owner_id, g.id, g.version, g.recipient_id)
        join access.grant_scopes gs on (gs.owner_id, gs.grant_id, gs.grant_version)
            = (g.owner_id, g.id, g.version)
        join identity.browser_devices b on (b.owner_id, b.id) = (g.recipient_id, gd.device_id)
        join access.upload_policies p on p.owner_id = g.owner_id
        join access.policy_metrics m on (m.owner_id, m.metric, m.kind) = (p.owner_id, gs.metric, gs.kind)
        join identity.phone_registrations ph on (ph.owner_id, ph.id) = (p.owner_id, p.phone_id)
        where g.id = access.ctx('grant') and g.owner_id = daily_records.owner_id
            and g.recipient_id = access.ctx('actor') and gd.device_id = access.ctx('device')
            and g.version = nullif(current_setting('sk.grant_version', true), '')::integer
            and g.state = 'active' and g.expires_at > statement_timestamp() and gd.approved_at is not null
            and b.disabled_at is null and ph.disabled_at is null
            and (gs.metric, gs.kind) = (daily_records.metric, daily_records.kind)
            and daily_records.report_day between gs.first_day and gs.last_day
            and p.generation = daily_records.generation and p.zone = daily_records.zone
            and m.enabled and p.summary_days > 0
            and daily_records.report_day >= greatest(m.first_day, p.summary_floor,
                nullif(current_setting('sk.local_day', true), '')::date - p.summary_days::integer)
            and daily_records.report_day < nullif(current_setting('sk.local_day', true), '')::date
    )
);
-- During maintenance the owner list is visible, but the maintenance context cannot act as a wearer.
alter policy scoped on access.upload_policies to safekin_app
    using (owner_id in (access.ctx('actor'), access.ctx('owner')) or access.housekeeping())
    with check (owner_id = access.ctx('actor') or (access.housekeeping() and owner_id = access.ctx('owner')));
alter policy scoped on access.access_grants to safekin_app
    using (owner_id = access.ctx('actor') or recipient_id = access.ctx('actor')
        or (access.housekeeping() and owner_id = access.ctx('owner')))
    with check (owner_id = access.ctx('actor') or recipient_id = access.ctx('actor'));
alter policy scoped on identity.phone_registrations to safekin_app
    with check (owner_id = access.ctx('actor'));
alter policy scoped on identity.browser_devices to safekin_app
    with check (owner_id = access.ctx('actor'));

-- DELETE also needs visibility of the candidates. No insertion or change is granted to the job.
create policy dispose_old_days on history.daily_records to safekin_app
    using (access.housekeeping() and access.ctx('actor') is null
        and owner_id = access.ctx('owner') and generation = access.ctx('generation')
        and report_day < nullif(current_setting('sk.oldest', true), '')::date)
    with check (false);
create policy dispose_receipts on sync.delivery_receipts to safekin_app
    using (access.housekeeping() and access.ctx('actor') is null
        and owner_id = access.ctx('owner') and generation = access.ctx('generation')
        and expires_at <= nullif(current_setting('sk.checked_at', true), '')::timestamptz)
    with check (false);
create index receipts_by_owner_expiry on sync.delivery_receipts(owner_id, generation, expires_at);

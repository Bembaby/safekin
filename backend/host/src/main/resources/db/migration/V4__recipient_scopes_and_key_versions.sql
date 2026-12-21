-- Make the second boundary match the queries the service makes (internal review F7, December 16, 2026).
-- A recipient sees and writes only the scopes of a grant made to it, not every scope of the owner.
alter policy scoped on access.grant_scopes to safekin_app
    using (owner_id = access.ctx('actor')
        or (owner_id = access.ctx('owner') and exists (
            select 1 from access.access_grants g
            where (g.owner_id, g.id, g.version)
                    = (grant_scopes.owner_id, grant_scopes.grant_id, grant_scopes.grant_version)
                and g.recipient_id = access.ctx('actor'))))
    with check (owner_id = access.ctx('actor')
        or (owner_id = access.ctx('owner') and exists (
            select 1 from access.access_grants g
            where (g.owner_id, g.id, g.version)
                    = (grant_scopes.owner_id, grant_scopes.grant_id, grant_scopes.grant_version)
                and g.recipient_id = access.ctx('actor'))));
-- A recipient reads only the envelopes of the grant version its decision was made for.
alter policy permitted_keys on history.key_envelopes to safekin_app using (
    owner_id = access.ctx('owner') and access.ctx('actor') = access.ctx('recipient')
    and grant_id = access.ctx('grant') and device_id = access.ctx('device')
    and grant_version = nullif(current_setting('sk.grant_version', true), '')::integer
    and exists (select 1 from history.daily_records d where d.owner_id = key_envelopes.owner_id
        and d.generation = key_envelopes.generation and d.record_id = key_envelopes.record_id
        and d.revision = key_envelopes.revision)
);

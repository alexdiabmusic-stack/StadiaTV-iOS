-- BannerTV Family backend, migration 001: households, devices, parent sessions, policies, approvals, requests, screen-time
-- usage, remote commands, activity and audit.
--
-- Security model (see Docs/PARENTAL_CONTROL_SECURITY.md):
--  * Tables live in schema `family`, which the API does not expose, with RLS on and no policies: nothing can read or write
--    them directly with the public key.
--  * Every access goes through a SECURITY DEFINER function in `public` that first authenticates the calling DEVICE
--    (device id + 32-byte secret, stored as SHA-256). A device belongs to exactly one household; every query is scoped to it.
--  * Administrative changes also need a PARENT SESSION: a short-lived token (10 min) issued only after the household PIN is
--    checked here (bcrypt), with lockouts after repeated failures. The role of the device (owner/admin/caregiver/member/kids)
--    caps what a parent session may change from that device.
--  * Temporary approvals are consumed atomically here, so a one-time approval cannot be replayed on another device/profile.

create extension if not exists pgcrypto with schema extensions;
create schema if not exists family;
revoke all on schema family from public, anon, authenticated;

create table family.households (
  id uuid primary key default gen_random_uuid(),
  name text not null default 'Home',
  time_zone text not null default 'America/Toronto',
  pin_hash text not null,
  pin_failures int not null default 0,
  pin_locked_until timestamptz,
  recovery_hash text not null,
  household_policy jsonb not null default '{}'::jsonb,
  policy_version bigint not null default 1,
  created_at timestamptz not null default now()
);

create table family.devices (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  secret_hash text not null,
  name text not null,
  kind text not null,
  role text not null check (role in ('owner','admin','caregiver','member','kids')),
  policy jsonb not null default '{}'::jsonb,
  revoked boolean not null default false,
  active_profile int,
  last_seen timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create index devices_household on family.devices(household_id);

create table family.pairing_codes (
  code_hash text primary key,
  household_id uuid not null references family.households(id) on delete cascade,
  role text not null check (role in ('admin','caregiver','member','kids')),
  expires_at timestamptz not null,
  used boolean not null default false,
  created_by uuid references family.devices(id) on delete set null
);

create table family.admin_sessions (
  token_hash text primary key,
  device_id uuid not null references family.devices(id) on delete cascade,
  household_id uuid not null references family.households(id) on delete cascade,
  expires_at timestamptz not null
);

create table family.profile_policies (
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null check (profile_index between 1 and 64),
  policy jsonb not null,
  version bigint not null default 1,
  updated_at timestamptz not null default now(),
  updated_by uuid,
  primary key (household_id, profile_index)
);

create table family.approvals (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null,
  body jsonb not null,
  expires_at timestamptz,
  uses_left int,
  revoked boolean not null default false,
  created_at timestamptz not null default now(),
  created_by uuid
);
create index approvals_household on family.approvals(household_id, profile_index);

create table family.requests (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null,
  body jsonb not null,
  status text not null default 'pending' check (status in ('pending','approved','declined','cancelled','expired')),
  device_id uuid references family.devices(id) on delete set null,
  created_at timestamptz not null default now(),
  decided_at timestamptz,
  decided_by uuid,
  approval_id uuid
);
create index requests_household on family.requests(household_id, status);

create table family.usage_events (
  session_id uuid not null,
  seq int not null,
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null,
  device_id uuid,
  day date not null,
  hour int not null default 0,
  seconds int not null check (seconds between 0 and 120),
  educational boolean not null default false,
  kind text not null default 'vod',
  title text,
  content_key text,
  recorded_at timestamptz not null default now(),
  primary key (session_id, seq)
);
create index usage_profile_day on family.usage_events(household_id, profile_index, day);

create table family.time_grants (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null,
  day date not null,
  minutes int not null check (minutes between -600 and 600),
  reason text,
  created_at timestamptz not null default now(),
  created_by uuid
);
create index grants_profile_day on family.time_grants(household_id, profile_index, day);

create table family.profile_state (
  household_id uuid not null references family.households(id) on delete cascade,
  profile_index int not null,
  paused_until timestamptz,
  paused_indefinitely boolean not null default false,
  downtime_until timestamptz,
  updated_at timestamptz not null default now(),
  primary key (household_id, profile_index)
);

create table family.commands (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  target_device uuid references family.devices(id) on delete cascade,
  profile_index int,
  kind text not null,
  payload jsonb not null default '{}'::jsonb,
  status text not null default 'pending' check (status in ('pending','delivered','applied','failed')),
  error text,
  created_at timestamptz not null default now(),
  delivered_at timestamptz,
  applied_at timestamptz,
  created_by uuid
);
create index commands_target on family.commands(target_device, status);

create table family.live_sessions (
  session_id uuid primary key,
  household_id uuid not null references family.households(id) on delete cascade,
  device_id uuid references family.devices(id) on delete cascade,
  profile_index int not null,
  title text,
  content_key text,
  kind text,
  started_at timestamptz not null default now(),
  heartbeat_at timestamptz not null default now(),
  ended boolean not null default false
);
create index live_sessions_household on family.live_sessions(household_id, ended);

create table family.watchlist (
  household_id uuid not null references family.households(id) on delete cascade,
  content_key text not null,
  body jsonb not null,
  added_at timestamptz not null default now(),
  added_by uuid,
  primary key (household_id, content_key)
);

create table family.collections (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references family.households(id) on delete cascade,
  body jsonb not null,
  updated_at timestamptz not null default now()
);

create table family.audit (
  id bigserial primary key,
  household_id uuid not null references family.households(id) on delete cascade,
  device_id uuid,
  action text not null,
  detail jsonb not null default '{}'::jsonb,
  at timestamptz not null default now()
);
create index audit_household on family.audit(household_id, at desc);

do $$
declare t text;
begin
  for t in select tablename from pg_tables where schemaname = 'family' loop
    execute format('alter table family.%I enable row level security', t);
    execute format('revoke all on family.%I from public, anon, authenticated', t);
  end loop;
end $$;

-- ---------------------------------------------------------------------------------------------------------- helpers

create or replace function family._hash(p text) returns text language sql immutable set search_path = ''
as $$ select encode(extensions.digest(p, 'sha256'), 'hex') $$;

create or replace function family._rank(p_role text) returns int language sql immutable set search_path = ''
as $$ select case p_role when 'owner' then 4 when 'admin' then 3 when 'caregiver' then 2 when 'member' then 1 else 0 end $$;

create or replace function family._code() returns text language plpgsql volatile set search_path = ''
as $$
declare alphabet text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; b bytea := extensions.gen_random_bytes(10); r text := ''; i int;
begin
  for i in 0..9 loop r := r || substr(alphabet, (get_byte(b, i) % 32) + 1, 1); end loop;
  return substr(r, 1, 5) || '-' || substr(r, 6, 5);
end $$;

create or replace function family._device(p_device uuid, p_secret text) returns family.devices
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  select * into d from family.devices where id = p_device and secret_hash = family._hash(coalesce(p_secret, ''));
  if not found then raise exception 'device_not_recognised' using errcode = '28000'; end if;
  if d.revoked then raise exception 'device_revoked' using errcode = '28000'; end if;
  update family.devices set last_seen = now() where id = d.id;
  return d;
end $$;

create or replace function family._admin(d family.devices, p_token text, p_min_role text) returns void
language plpgsql security definer set search_path = ''
as $$
begin
  if family._rank(d.role) < family._rank(p_min_role) then raise exception 'role_too_low' using errcode = '42501'; end if;
  if not exists (
    select 1 from family.admin_sessions
    where token_hash = family._hash(coalesce(p_token, '')) and device_id = d.id and household_id = d.household_id and expires_at > now()
  ) then raise exception 'admin_auth_required' using errcode = '42501'; end if;
end $$;

create or replace function family._audit(d family.devices, p_action text, p_detail jsonb) returns void
language sql security definer set search_path = ''
as $$ insert into family.audit(household_id, device_id, action, detail) values (d.household_id, d.id, p_action, coalesce(p_detail, '{}'::jsonb)) $$;

create or replace function family._today(p_household uuid) returns date language sql stable security definer set search_path = ''
as $$ select (now() at time zone (select time_zone from family.households where id = p_household))::date $$;

create or replace function family._valid_pin(p_pin text) returns boolean language sql immutable set search_path = ''
as $$ select p_pin ~ '^[0-9]{4,8}$' and p_pin not in ('0000','1111','1234','4321','2222','3333','4444','5555','6666','7777','8888','9999','1212','0123','123456','000000','111111','654321') $$;

-- Lockout ladder shared by PIN and recovery-code checks: 5 free tries, then 1, 5, 15, 60 minutes.
create or replace function family._lock_minutes(p_failures int) returns int language sql immutable set search_path = ''
as $$ select case when p_failures < 5 then 0 when p_failures = 5 then 1 when p_failures = 6 then 5 when p_failures = 7 then 15 else 60 end $$;

-- ---------------------------------------------------------------------------------------------------------- household setup

create or replace function public.family_create_household(
  p_name text, p_time_zone text, p_pin text, p_device_name text, p_device_kind text
) returns jsonb language plpgsql security definer set search_path = ''
as $$
declare h uuid; dev uuid; secret text := encode(extensions.gen_random_bytes(32), 'hex'); recovery text := family._code() || '-' || family._code();
begin
  if not family._valid_pin(p_pin) then raise exception 'weak_pin' using errcode = '22023'; end if;
  if not exists (select 1 from pg_catalog.pg_timezone_names where name = p_time_zone) then raise exception 'bad_time_zone' using errcode = '22023'; end if;
  insert into family.households(name, time_zone, pin_hash, recovery_hash)
    values (left(coalesce(nullif(trim(p_name), ''), 'Home'), 60), p_time_zone, extensions.crypt(p_pin, extensions.gen_salt('bf', 10)), extensions.crypt(recovery, extensions.gen_salt('bf', 10)))
    returning id into h;
  insert into family.devices(household_id, secret_hash, name, kind, role)
    values (h, family._hash(secret), left(coalesce(nullif(trim(p_device_name), ''), 'Device'), 60), left(coalesce(p_device_kind, 'unknown'), 20), 'owner')
    returning id into dev;
  insert into family.audit(household_id, device_id, action) values (h, dev, 'household_created');
  return jsonb_build_object('household_id', h, 'device_id', dev, 'device_secret', secret, 'recovery_code', recovery, 'role', 'owner');
end $$;

create or replace function public.family_join(p_code text, p_device_name text, p_device_kind text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare c family.pairing_codes; dev uuid; secret text := encode(extensions.gen_random_bytes(32), 'hex');
begin
  select * into c from family.pairing_codes where code_hash = family._hash(upper(trim(coalesce(p_code, '')))) for update;
  if not found or c.used or c.expires_at < now() then raise exception 'code_invalid' using errcode = '28000'; end if;
  update family.pairing_codes set used = true where code_hash = c.code_hash;
  insert into family.devices(household_id, secret_hash, name, kind, role)
    values (c.household_id, family._hash(secret), left(coalesce(nullif(trim(p_device_name), ''), 'Device'), 60), left(coalesce(p_device_kind, 'unknown'), 20), c.role)
    returning id into dev;
  insert into family.audit(household_id, device_id, action, detail) values (c.household_id, dev, 'device_joined', jsonb_build_object('role', c.role));
  return jsonb_build_object('household_id', c.household_id, 'device_id', dev, 'device_secret', secret, 'role', c.role);
end $$;

create or replace function public.family_create_pairing(p_device uuid, p_secret text, p_admin text, p_role text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; code text := family._code(); exp timestamptz := now() + interval '10 minutes';
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  if p_role not in ('admin','caregiver','member','kids') or family._rank(p_role) > family._rank(d.role) then
    raise exception 'role_too_low' using errcode = '42501';
  end if;
  insert into family.pairing_codes(code_hash, household_id, role, expires_at, created_by) values (family._hash(code), d.household_id, p_role, exp, d.id);
  perform family._audit(d, 'pairing_code_created', jsonb_build_object('role', p_role));
  return jsonb_build_object('code', code, 'expires_at', exp);
end $$;

-- ---------------------------------------------------------------------------------------------------------- parent sessions

create or replace function public.family_admin_login(p_device uuid, p_secret text, p_pin text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; hh family.households; token text; exp timestamptz; mins int;
begin
  d := family._device(p_device, p_secret);
  select * into hh from family.households where id = d.household_id for update;
  if hh.pin_locked_until is not null and hh.pin_locked_until > now() then
    return jsonb_build_object('ok', false, 'error', 'locked', 'retry_after', ceil(extract(epoch from hh.pin_locked_until - now())));
  end if;
  if hh.pin_hash <> extensions.crypt(coalesce(p_pin, ''), hh.pin_hash) then
    mins := family._lock_minutes(hh.pin_failures + 1);
    update family.households set pin_failures = pin_failures + 1,
      pin_locked_until = case when mins > 0 then now() + make_interval(mins => mins) else null end
      where id = hh.id;
    insert into family.audit(household_id, device_id, action) values (hh.id, d.id, 'pin_failed');
    return jsonb_build_object('ok', false, 'error', 'wrong_pin', 'retry_after', mins * 60);
  end if;
  update family.households set pin_failures = 0, pin_locked_until = null where id = hh.id;
  delete from family.admin_sessions where device_id = d.id or expires_at < now();
  token := encode(extensions.gen_random_bytes(32), 'hex');
  exp := now() + interval '10 minutes';
  insert into family.admin_sessions(token_hash, device_id, household_id, expires_at) values (family._hash(token), d.id, d.household_id, exp);
  insert into family.audit(household_id, device_id, action) values (hh.id, d.id, 'parent_unlocked');
  return jsonb_build_object('ok', true, 'token', token, 'expires_at', exp, 'role', d.role);
end $$;

create or replace function public.family_admin_logout(p_device uuid, p_secret text, p_token text) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  delete from family.admin_sessions where token_hash = family._hash(coalesce(p_token, '')) and device_id = d.id;
end $$;

create or replace function public.family_change_pin(p_device uuid, p_secret text, p_admin text, p_new_pin text) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'owner');
  if not family._valid_pin(p_new_pin) then raise exception 'weak_pin' using errcode = '22023'; end if;
  update family.households set pin_hash = extensions.crypt(p_new_pin, extensions.gen_salt('bf', 10)), pin_failures = 0, pin_locked_until = null where id = d.household_id;
  delete from family.admin_sessions where household_id = d.household_id and device_id <> d.id;
  perform family._audit(d, 'pin_changed', null);
end $$;

-- PIN recovery with the code shown once when the household was created. Same lockout ladder as the PIN.
create or replace function public.family_reset_pin(p_device uuid, p_secret text, p_recovery text, p_new_pin text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; hh family.households; mins int;
begin
  d := family._device(p_device, p_secret);
  if family._rank(d.role) < family._rank('admin') then raise exception 'role_too_low' using errcode = '42501'; end if;
  select * into hh from family.households where id = d.household_id for update;
  if hh.pin_locked_until is not null and hh.pin_locked_until > now() then
    return jsonb_build_object('ok', false, 'error', 'locked', 'retry_after', ceil(extract(epoch from hh.pin_locked_until - now())));
  end if;
  if hh.recovery_hash <> extensions.crypt(upper(trim(coalesce(p_recovery, ''))), hh.recovery_hash) then
    mins := family._lock_minutes(hh.pin_failures + 1);
    update family.households set pin_failures = pin_failures + 1,
      pin_locked_until = case when mins > 0 then now() + make_interval(mins => mins) else null end where id = hh.id;
    insert into family.audit(household_id, device_id, action) values (hh.id, d.id, 'recovery_failed');
    return jsonb_build_object('ok', false, 'error', 'wrong_code', 'retry_after', mins * 60);
  end if;
  if not family._valid_pin(p_new_pin) then raise exception 'weak_pin' using errcode = '22023'; end if;
  update family.households set pin_hash = extensions.crypt(p_new_pin, extensions.gen_salt('bf', 10)), pin_failures = 0, pin_locked_until = null where id = hh.id;
  delete from family.admin_sessions where household_id = hh.id;
  insert into family.audit(household_id, device_id, action) values (hh.id, d.id, 'pin_reset_with_recovery');
  return jsonb_build_object('ok', true);
end $$;

-- ---------------------------------------------------------------------------------------------------------- sync

create or replace function public.family_pull(p_device uuid, p_secret text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; hh family.households; today date; week_start date; is_parent boolean; result jsonb;
begin
  d := family._device(p_device, p_secret);
  select * into hh from family.households where id = d.household_id;
  today := family._today(hh.id);
  week_start := today - ((extract(isodow from today)::int) - 1);
  is_parent := family._rank(d.role) >= family._rank('caregiver');
  update family.commands set status = 'delivered', delivered_at = now() where target_device = d.id and status = 'pending';
  select jsonb_build_object(
    'server_now', (extract(epoch from now()) * 1000)::bigint,
    'today', today,
    'household', jsonb_build_object('id', hh.id, 'name', hh.name, 'time_zone', hh.time_zone, 'policy', hh.household_policy, 'version', hh.policy_version),
    'me', jsonb_build_object('id', d.id, 'role', d.role, 'name', d.name, 'policy', d.policy),
    'devices', coalesce((select jsonb_agg(jsonb_build_object('id', x.id, 'name', x.name, 'kind', x.kind, 'role', x.role, 'policy', x.policy,
        'revoked', x.revoked, 'active_profile', x.active_profile, 'last_seen', (extract(epoch from x.last_seen) * 1000)::bigint) order by x.created_at)
        from family.devices x where x.household_id = hh.id and (is_parent or x.id = d.id)), '[]'::jsonb),
    'policies', coalesce((select jsonb_agg(jsonb_build_object('profile_index', p.profile_index, 'policy', p.policy, 'version', p.version))
        from family.profile_policies p where p.household_id = hh.id), '[]'::jsonb),
    'approvals', coalesce((select jsonb_agg(a.body || jsonb_build_object('id', a.id, 'profileIndex', a.profile_index, 'usesLeft', a.uses_left, 'revoked', a.revoked))
        from family.approvals a where a.household_id = hh.id and not a.revoked and (a.expires_at is null or a.expires_at > now()) and (a.uses_left is null or a.uses_left > 0)), '[]'::jsonb),
    'requests', coalesce((select jsonb_agg(r.body || jsonb_build_object('id', r.id, 'profileIndex', r.profile_index, 'status', initcap(r.status),
        'createdAtMs', (extract(epoch from r.created_at) * 1000)::bigint) order by r.created_at desc)
        from family.requests r where r.household_id = hh.id and (is_parent or r.device_id = d.id) and r.created_at > now() - interval '7 days'), '[]'::jsonb),
    'state', coalesce((select jsonb_agg(jsonb_build_object('profile_index', s.profile_index,
        'paused_until', (extract(epoch from s.paused_until) * 1000)::bigint, 'paused_indefinitely', s.paused_indefinitely,
        'downtime_until', (extract(epoch from s.downtime_until) * 1000)::bigint))
        from family.profile_state s where s.household_id = hh.id), '[]'::jsonb),
    'usage', coalesce((select jsonb_agg(u) from (
        select profile_index,
          coalesce(sum(seconds) filter (where day = today and not educational), 0) as today_seconds,
          coalesce(sum(seconds) filter (where day = today and educational), 0) as today_educational_seconds,
          coalesce(sum(seconds) filter (where day >= week_start), 0) as week_seconds
        from family.usage_events where household_id = hh.id and day >= least(week_start, today) group by profile_index) u), '[]'::jsonb),
    'grants', coalesce((select jsonb_agg(g) from (
        select profile_index, sum(minutes) as minutes from family.time_grants where household_id = hh.id and day = today group by profile_index) g), '[]'::jsonb),
    'commands', coalesce((select jsonb_agg(jsonb_build_object('id', c.id, 'kind', c.kind, 'profile_index', c.profile_index, 'payload', c.payload) order by c.created_at)
        from family.commands c where c.target_device = d.id and c.status = 'delivered'), '[]'::jsonb),
    'live', case when is_parent then coalesce((select jsonb_agg(jsonb_build_object('session_id', l.session_id, 'device_id', l.device_id, 'profile_index', l.profile_index,
        'title', l.title, 'kind', l.kind, 'started_at', (extract(epoch from l.started_at) * 1000)::bigint))
        from family.live_sessions l where l.household_id = hh.id and not l.ended and l.heartbeat_at > now() - interval '2 minutes'), '[]'::jsonb) else '[]'::jsonb end,
    'watchlist', coalesce((select jsonb_agg(w.body || jsonb_build_object('key', w.content_key) order by w.added_at desc) from family.watchlist w where w.household_id = hh.id), '[]'::jsonb),
    'collections', coalesce((select jsonb_agg(c.body || jsonb_build_object('id', c.id)) from family.collections c where c.household_id = hh.id), '[]'::jsonb)
  ) into result;
  return result;
end $$;

-- ---------------------------------------------------------------------------------------------------------- policies

create or replace function public.family_put_policy(p_device uuid, p_secret text, p_admin text, p_profile int, p_policy jsonb, p_expected_version bigint)
returns bigint language plpgsql security definer set search_path = ''
as $$
declare d family.devices; v bigint;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  select version into v from family.profile_policies where household_id = d.household_id and profile_index = p_profile for update;
  if found and p_expected_version is not null and v <> p_expected_version then raise exception 'version_conflict' using errcode = '40001'; end if;
  insert into family.profile_policies(household_id, profile_index, policy, version, updated_by)
    values (d.household_id, p_profile, p_policy, coalesce(v, 0) + 1, d.id)
    on conflict (household_id, profile_index) do update set policy = excluded.policy, version = excluded.version, updated_at = now(), updated_by = d.id;
  perform family._audit(d, 'policy_changed', jsonb_build_object('profile', p_profile, 'version', coalesce(v, 0) + 1));
  return coalesce(v, 0) + 1;
end $$;

create or replace function public.family_put_household_policy(p_device uuid, p_secret text, p_admin text, p_policy jsonb, p_name text, p_time_zone text)
returns bigint language plpgsql security definer set search_path = ''
as $$
declare d family.devices; v bigint;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'owner');
  if p_time_zone is not null and not exists (select 1 from pg_catalog.pg_timezone_names where name = p_time_zone) then raise exception 'bad_time_zone' using errcode = '22023'; end if;
  update family.households set household_policy = coalesce(p_policy, household_policy), name = coalesce(left(nullif(trim(p_name), ''), 60), name),
    time_zone = coalesce(p_time_zone, time_zone), policy_version = policy_version + 1 where id = d.household_id returning policy_version into v;
  perform family._audit(d, 'household_policy_changed', null);
  return v;
end $$;

create or replace function public.family_update_device(p_device uuid, p_secret text, p_admin text, p_target uuid, p_name text, p_role text, p_policy jsonb, p_revoked boolean)
returns void language plpgsql security definer set search_path = ''
as $$
declare d family.devices; t family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  select * into t from family.devices where id = p_target and household_id = d.household_id for update;
  if not found then raise exception 'not_found' using errcode = '42704'; end if;
  if t.role = 'owner' and t.id <> d.id then raise exception 'role_too_low' using errcode = '42501'; end if;
  if p_role is not null and (p_role = 'owner' or family._rank(p_role) > family._rank(d.role)) then raise exception 'role_too_low' using errcode = '42501'; end if;
  update family.devices set name = coalesce(left(nullif(trim(p_name), ''), 60), name), role = coalesce(p_role, role),
    policy = coalesce(p_policy, policy), revoked = coalesce(p_revoked, revoked) where id = t.id;
  if coalesce(p_revoked, false) then delete from family.admin_sessions where device_id = t.id; end if;
  perform family._audit(d, case when coalesce(p_revoked, false) then 'device_revoked' else 'device_changed' end, jsonb_build_object('device', t.id));
end $$;

-- ---------------------------------------------------------------------------------------------------------- approvals & requests

create or replace function public.family_submit_request(p_device uuid, p_secret text, p_profile int, p_body jsonb) returns uuid
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; rid uuid;
begin
  d := family._device(p_device, p_secret);
  if (select count(*) from family.requests where household_id = d.household_id and profile_index = p_profile and status = 'pending') >= 20 then
    raise exception 'too_many_requests' using errcode = '53400';
  end if;
  insert into family.requests(household_id, profile_index, body, device_id) values (d.household_id, p_profile, p_body, d.id) returning requests.id into rid;
  return rid;
end $$;

create or replace function public.family_decide_request(p_device uuid, p_secret text, p_admin text, p_request uuid, p_status text, p_approval jsonb, p_expires_at bigint, p_uses int)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare d family.devices; r family.requests; aid uuid;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  select * into r from family.requests where id = p_request and household_id = d.household_id for update;
  if not found then raise exception 'not_found' using errcode = '42704'; end if;
  if r.status <> 'pending' then raise exception 'already_decided' using errcode = '55000'; end if;
  if p_status not in ('approved','declined') then raise exception 'bad_status' using errcode = '22023'; end if;
  if p_status = 'approved' and p_approval is not null then
    insert into family.approvals(household_id, profile_index, body, expires_at, uses_left, created_by)
      values (d.household_id, r.profile_index, p_approval, case when p_expires_at is null then null else to_timestamp(p_expires_at / 1000.0) end, p_uses, d.id)
      returning id into aid;
  end if;
  update family.requests set status = p_status, decided_at = now(), decided_by = d.id, approval_id = aid where id = r.id;
  perform family._audit(d, 'request_' || p_status, jsonb_build_object('request', r.id, 'profile', r.profile_index));
  return aid;
end $$;

create or replace function public.family_grant_approval(p_device uuid, p_secret text, p_admin text, p_profile int, p_body jsonb, p_expires_at bigint, p_uses int)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare d family.devices; aid uuid;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  insert into family.approvals(household_id, profile_index, body, expires_at, uses_left, created_by)
    values (d.household_id, p_profile, p_body, case when p_expires_at is null then null else to_timestamp(p_expires_at / 1000.0) end, p_uses, d.id)
    returning id into aid;
  perform family._audit(d, 'approval_granted', jsonb_build_object('profile', p_profile, 'approval', aid));
  return aid;
end $$;

create or replace function public.family_revoke_approval(p_device uuid, p_secret text, p_admin text, p_approval uuid) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  update family.approvals set revoked = true where id = p_approval and household_id = d.household_id;
  perform family._audit(d, 'approval_revoked', jsonb_build_object('approval', p_approval));
end $$;

-- Uses one viewing of a one-time approval. Bound to the household AND the profile, atomic, so it cannot be replayed.
create or replace function public.family_consume_approval(p_device uuid, p_secret text, p_approval uuid, p_profile int) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; n int;
begin
  d := family._device(p_device, p_secret);
  update family.approvals set uses_left = uses_left - 1
    where id = p_approval and household_id = d.household_id and profile_index = p_profile and not revoked
      and (expires_at is null or expires_at > now()) and (uses_left is null or uses_left > 0);
  get diagnostics n = row_count;
  return n = 1;
end $$;

-- ---------------------------------------------------------------------------------------------------------- screen time

-- Usage arrives in small slices (<= 120 s each) keyed by (session, seq): resending a slice changes nothing. Recent slices are
-- dated by the server's clock; slices from offline viewing keep the device's time but only within the last 7 days.
create or replace function public.family_report_usage(p_device uuid, p_secret text, p_events jsonb) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; tz text; e jsonb; at timestamptz; local_ts timestamp;
begin
  d := family._device(p_device, p_secret);
  select time_zone into tz from family.households where id = d.household_id;
  for e in select * from jsonb_array_elements(coalesce(p_events, '[]'::jsonb)) loop
    at := to_timestamp(coalesce((e->>'at')::bigint, (extract(epoch from now()) * 1000)::bigint) / 1000.0);
    if at > now() - interval '10 minutes' or at > now() then at := now(); end if;
    if at < now() - interval '7 days' then continue; end if;
    local_ts := at at time zone tz;
    insert into family.usage_events(session_id, seq, household_id, profile_index, device_id, day, hour, seconds, educational, kind, title, content_key)
      values ((e->>'session_id')::uuid, (e->>'seq')::int, d.household_id, (e->>'profile_index')::int, d.id, local_ts::date, extract(hour from local_ts)::int,
              least(greatest(coalesce((e->>'seconds')::int, 0), 0), 120), coalesce((e->>'educational')::boolean, false),
              left(coalesce(e->>'kind', 'vod'), 20), left(e->>'title', 200), left(e->>'content_key', 100))
      on conflict (session_id, seq) do nothing;
    insert into family.live_sessions(session_id, household_id, device_id, profile_index, title, content_key, kind)
      values ((e->>'session_id')::uuid, d.household_id, d.id, (e->>'profile_index')::int, left(e->>'title', 200), left(e->>'content_key', 100), left(e->>'kind', 20))
      on conflict (session_id) do update set heartbeat_at = now(), ended = false;
  end loop;
  update family.devices set active_profile = coalesce((p_events->-1->>'profile_index')::int, active_profile) where id = d.id;
  return jsonb_build_object('ok', true, 'server_now', (extract(epoch from now()) * 1000)::bigint);
end $$;

create or replace function public.family_end_session(p_device uuid, p_secret text, p_session uuid) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  update family.live_sessions set ended = true where session_id = p_session and device_id = d.id;
end $$;

create or replace function public.family_add_time(p_device uuid, p_secret text, p_admin text, p_profile int, p_minutes int, p_reason text) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  insert into family.time_grants(household_id, profile_index, day, minutes, reason, created_by) values (d.household_id, p_profile, family._today(d.household_id), p_minutes, left(p_reason, 200), d.id);
  perform family._audit(d, 'time_added', jsonb_build_object('profile', p_profile, 'minutes', p_minutes));
end $$;

create or replace function public.family_set_profile_state(p_device uuid, p_secret text, p_admin text, p_profile int, p_paused_until bigint, p_paused_indefinitely boolean, p_downtime_until bigint)
returns void language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  insert into family.profile_state(household_id, profile_index, paused_until, paused_indefinitely, downtime_until)
    values (d.household_id, p_profile, case when p_paused_until is null then null else to_timestamp(p_paused_until / 1000.0) end, coalesce(p_paused_indefinitely, false),
            case when p_downtime_until is null then null else to_timestamp(p_downtime_until / 1000.0) end)
    on conflict (household_id, profile_index) do update set paused_until = excluded.paused_until, paused_indefinitely = excluded.paused_indefinitely,
      downtime_until = excluded.downtime_until, updated_at = now();
  perform family._audit(d, 'profile_state_changed', jsonb_build_object('profile', p_profile, 'paused', coalesce(p_paused_indefinitely, false) or p_paused_until is not null));
end $$;

-- ---------------------------------------------------------------------------------------------------------- remote commands

create or replace function public.family_send_command(p_device uuid, p_secret text, p_admin text, p_target uuid, p_profile int, p_kind text, p_payload jsonb)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare d family.devices; cid uuid;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  if p_kind not in ('stop','pause','resume','lock','unlock','refresh','sign_out') then raise exception 'bad_command' using errcode = '22023'; end if;
  if not exists (select 1 from family.devices where id = p_target and household_id = d.household_id) then raise exception 'not_found' using errcode = '42704'; end if;
  insert into family.commands(household_id, target_device, profile_index, kind, payload, created_by) values (d.household_id, p_target, p_profile, p_kind, coalesce(p_payload, '{}'::jsonb), d.id)
    returning id into cid;
  perform family._audit(d, 'command_sent', jsonb_build_object('kind', p_kind, 'target', p_target));
  return cid;
end $$;

create or replace function public.family_ack_command(p_device uuid, p_secret text, p_command uuid, p_status text, p_error text) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  if p_status not in ('applied','failed') then raise exception 'bad_status' using errcode = '22023'; end if;
  update family.commands set status = p_status, error = left(p_error, 200), applied_at = now() where id = p_command and target_device = d.id;
end $$;

create or replace function public.family_command_status(p_device uuid, p_secret text, p_admin text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  return coalesce((select jsonb_agg(jsonb_build_object('id', c.id, 'target', c.target_device, 'kind', c.kind, 'status', c.status, 'error', c.error,
    'created_at', (extract(epoch from c.created_at) * 1000)::bigint) order by c.created_at desc)
    from family.commands c where c.household_id = d.household_id and c.created_at > now() - interval '2 days'), '[]'::jsonb);
end $$;

-- ---------------------------------------------------------------------------------------------------------- activity, data rights

create or replace function public.family_activity(p_device uuid, p_secret text, p_admin text, p_profile int, p_days int) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; since date;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  since := family._today(d.household_id) - greatest(least(coalesce(p_days, 7), 90), 1) + 1;
  return jsonb_build_object(
    'by_day', coalesce((select jsonb_agg(x order by x.day) from (select day, sum(seconds) seconds from family.usage_events
        where household_id = d.household_id and profile_index = p_profile and day >= since group by day) x), '[]'::jsonb),
    'by_kind', coalesce((select jsonb_agg(x) from (select kind, educational, sum(seconds) seconds from family.usage_events
        where household_id = d.household_id and profile_index = p_profile and day >= since group by kind, educational) x), '[]'::jsonb),
    'by_hour', coalesce((select jsonb_agg(x order by x.hour) from (select hour, sum(seconds) seconds from family.usage_events
        where household_id = d.household_id and profile_index = p_profile and day >= since group by hour) x), '[]'::jsonb),
    'by_device', coalesce((select jsonb_agg(x) from (select coalesce(v.name, 'Removed device') device, sum(u.seconds) seconds from family.usage_events u
        left join family.devices v on v.id = u.device_id where u.household_id = d.household_id and u.profile_index = p_profile and u.day >= since group by v.name) x), '[]'::jsonb),
    'top_titles', coalesce((select jsonb_agg(x) from (select title, content_key, kind, sum(seconds) seconds from family.usage_events
        where household_id = d.household_id and profile_index = p_profile and day >= since and title is not null
        group by title, content_key, kind order by sum(seconds) desc limit 15) x), '[]'::jsonb),
    'requests', coalesce((select jsonb_agg(x) from (select status, count(*) n from family.requests
        where household_id = d.household_id and profile_index = p_profile and created_at::date >= since group by status) x), '[]'::jsonb)
  );
end $$;

create or replace function public.family_audit_log(p_device uuid, p_secret text, p_admin text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  return coalesce((select jsonb_agg(jsonb_build_object('action', a.action, 'device', v.name, 'detail', a.detail, 'at', (extract(epoch from a.at) * 1000)::bigint) order by a.at desc)
    from (select * from family.audit where household_id = d.household_id order by at desc limit 200) a left join family.devices v on v.id = a.device_id), '[]'::jsonb);
end $$;

create or replace function public.family_delete_profile_data(p_device uuid, p_secret text, p_admin text, p_profile int) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'owner');
  delete from family.usage_events where household_id = d.household_id and profile_index = p_profile;
  delete from family.live_sessions where household_id = d.household_id and profile_index = p_profile;
  delete from family.approvals where household_id = d.household_id and profile_index = p_profile;
  delete from family.requests where household_id = d.household_id and profile_index = p_profile;
  delete from family.time_grants where household_id = d.household_id and profile_index = p_profile;
  delete from family.profile_state where household_id = d.household_id and profile_index = p_profile;
  delete from family.profile_policies where household_id = d.household_id and profile_index = p_profile;
  perform family._audit(d, 'profile_data_deleted', jsonb_build_object('profile', p_profile));
end $$;

create or replace function public.family_trim_history(p_device uuid, p_secret text, p_admin text, p_keep_days int) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  delete from family.usage_events where household_id = d.household_id and day < family._today(d.household_id) - greatest(p_keep_days, 7);
  perform family._audit(d, 'history_trimmed', jsonb_build_object('keep_days', p_keep_days));
end $$;

create or replace function public.family_export(p_device uuid, p_secret text, p_admin text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'owner');
  perform family._audit(d, 'data_exported', null);
  return jsonb_build_object(
    'household', (select jsonb_build_object('name', name, 'time_zone', time_zone, 'policy', household_policy, 'created_at', created_at) from family.households where id = d.household_id),
    'devices', (select jsonb_agg(jsonb_build_object('name', name, 'kind', kind, 'role', role, 'policy', policy, 'revoked', revoked, 'last_seen', last_seen)) from family.devices where household_id = d.household_id),
    'policies', (select jsonb_agg(jsonb_build_object('profile_index', profile_index, 'policy', policy, 'version', version)) from family.profile_policies where household_id = d.household_id),
    'approvals', (select jsonb_agg(body || jsonb_build_object('profile_index', profile_index, 'revoked', revoked)) from family.approvals where household_id = d.household_id),
    'requests', (select jsonb_agg(body || jsonb_build_object('status', status, 'created_at', created_at)) from family.requests where household_id = d.household_id),
    'usage', (select jsonb_agg(jsonb_build_object('profile_index', profile_index, 'day', day, 'seconds', seconds, 'kind', kind, 'title', title)) from family.usage_events where household_id = d.household_id),
    'audit', (select jsonb_agg(jsonb_build_object('action', action, 'at', at)) from family.audit where household_id = d.household_id)
  );
end $$;

create or replace function public.family_delete_household(p_device uuid, p_secret text, p_admin text) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'owner');
  delete from family.households where id = d.household_id;
end $$;

-- ---------------------------------------------------------------------------------------------------------- family watchlist & parent collections

create or replace function public.family_watchlist_put(p_device uuid, p_secret text, p_key text, p_body jsonb, p_remove boolean) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  if coalesce(p_remove, false) then
    delete from family.watchlist where household_id = d.household_id and content_key = p_key;
  else
    insert into family.watchlist(household_id, content_key, body, added_by) values (d.household_id, left(p_key, 100), p_body, d.id)
      on conflict (household_id, content_key) do update set body = excluded.body;
  end if;
end $$;

create or replace function public.family_put_collection(p_device uuid, p_secret text, p_admin text, p_id uuid, p_body jsonb, p_remove boolean) returns uuid
language plpgsql security definer set search_path = ''
as $$
declare d family.devices; cid uuid := p_id;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'caregiver');
  if coalesce(p_remove, false) then
    delete from family.collections where id = p_id and household_id = d.household_id; return p_id;
  end if;
  if cid is null then
    insert into family.collections(household_id, body) values (d.household_id, p_body) returning id into cid;
  else
    update family.collections set body = p_body, updated_at = now() where id = cid and household_id = d.household_id;
  end if;
  return cid;
end $$;

-- Only the public RPCs are callable with the publishable key; helpers are not.
revoke all on all functions in schema family from public, anon, authenticated;
do $$
declare f text;
begin
  for f in select p.oid::regprocedure::text from pg_proc p join pg_namespace n on n.oid = p.pronamespace
           where n.nspname = 'public' and p.proname like 'family\_%' loop
    execute format('revoke all on function %s from public', f);
    execute format('grant execute on function %s to anon, authenticated', f);
  end loop;
end $$;

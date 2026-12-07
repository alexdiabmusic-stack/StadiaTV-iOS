-- A parent who unlocks with the household PIN on a kids-only device may do caregiver actions there (add time, approve a
-- request, pause), never admin or owner ones.
create or replace function family._admin(d family.devices, p_token text, p_min_role text) returns void
language plpgsql security definer set search_path = ''
as $$
declare effective text := case when d.role = 'kids' then 'caregiver' else d.role end;
begin
  if family._rank(effective) < family._rank(p_min_role) then raise exception 'role_too_low' using errcode = '42501'; end if;
  if not exists (
    select 1 from family.admin_sessions
    where token_hash = family._hash(coalesce(p_token, '')) and device_id = d.id and household_id = d.household_id and expires_at > now()
  ) then raise exception 'admin_auth_required' using errcode = '42501'; end if;
end $$;
revoke all on function family._admin(family.devices, text, text) from public, anon, authenticated;

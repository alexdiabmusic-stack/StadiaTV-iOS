-- Clearing one profile's viewing history without touching its rules.
--
-- family_delete_profile_data also removes the profile's policy, which turns it back into an unrestricted profile, so the
-- privacy screen must not use it to "clear history". This function removes only past viewing records and decided
-- requests. Today's viewing is kept on purpose: it counts towards today's screen time, and clearing it would hand the
-- child extra time.

create or replace function public.family_clear_profile_history(p_device uuid, p_secret text, p_admin text, p_profile int) returns void
language plpgsql security definer set search_path = ''
as $$
declare d family.devices;
begin
  d := family._device(p_device, p_secret);
  perform family._admin(d, p_admin, 'admin');
  delete from family.usage_events
    where household_id = d.household_id and profile_index = p_profile and day < family._today(d.household_id);
  delete from family.requests
    where household_id = d.household_id and profile_index = p_profile and status <> 'pending';
  perform family._audit(d, 'profile_history_cleared', jsonb_build_object('profile', p_profile));
end $$;

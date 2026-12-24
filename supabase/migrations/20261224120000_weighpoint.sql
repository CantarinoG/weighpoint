-- Weighpoint shares one Supabase project (and one login) with Habitlock and braindump.
-- Everything it owns lives in its own "weighpoint" schema, so table names can't clash.

create schema weighpoint;

-- One weight for each day, always in kilograms.
create table weighpoint.weigh_ins (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  day date not null,
  kg numeric(6, 3) not null check (kg between 20 and 400),
  deleted boolean not null default false,
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp(),
  primary key (user_id, day)
);

-- From this day on, the person eats about this much a day.
create table weighpoint.calories (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  day date not null,
  kcal integer not null check (kcal between 500 and 8000),
  deleted boolean not null default false,
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp(),
  primary key (user_id, day)
);

-- One row for each person.
create table weighpoint.profile (
  user_id uuid primary key default auth.uid() references auth.users (id) on delete cascade,
  goal_kg numeric(6, 3) check (goal_kg between 20 and 400),
  height_cm smallint check (height_cm between 100 and 250),
  unit text not null default 'kg' check (unit in ('kg', 'lb')),
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp()
);

create index weigh_ins_sync on weighpoint.weigh_ins (user_id, synced_at);
create index calories_sync on weighpoint.calories (user_id, synced_at);

-- The latest edit wins, as in the app, in case two devices upload at once.
create function weighpoint.keep_newest() returns trigger language plpgsql set search_path = '' as $$
begin
  if tg_op = 'UPDATE' and new.updated_at < old.updated_at then
    return null;
  end if;
  new.synced_at := clock_timestamp();
  return new;
end $$;

create trigger keep_newest before insert or update on weighpoint.weigh_ins for each row execute function weighpoint.keep_newest();
create trigger keep_newest before insert or update on weighpoint.calories for each row execute function weighpoint.keep_newest();
create trigger keep_newest before insert or update on weighpoint.profile for each row execute function weighpoint.keep_newest();

-- Each person only sees and changes their own rows; without signing in there is no access at all.
alter table weighpoint.weigh_ins enable row level security;
alter table weighpoint.calories enable row level security;
alter table weighpoint.profile enable row level security;
create policy own_rows on weighpoint.weigh_ins for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
create policy own_rows on weighpoint.calories for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
create policy own_rows on weighpoint.profile for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);

-- Rows are marked as deleted rather than removed, so nobody needs delete rights.
grant usage on schema weighpoint to authenticated;
grant select, insert, update on weighpoint.weigh_ins, weighpoint.calories, weighpoint.profile to authenticated;

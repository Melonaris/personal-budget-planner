-- The app has one person: no users any more. What was stored on the user moves to app_settings, every user_id goes,
-- and each key that included user_id is rebuilt without it, so it keeps its meaning. No other value changes.
-- All pending migrations run in one transaction (spring.flyway.group), so a refusal leaves the database as it was.

do $$
declare
    users bigint;
begin
    select count(*) into users from app_user;
    if users > 1 then
        raise exception 'The database has % users, but this version has no users any more and keeps the data of exactly one. Nothing was changed. Back up the database, remove the users that are not the real one, then start again (or go back to the previous version).', users;
    end if;
end $$;

create table app_settings (
    key   varchar(50) primary key,
    value text        not null
);

-- birthday: yyyy-MM-dd, no row while none is entered
insert into app_settings (key, value)
select 'birthday', to_char(birthday, 'YYYY-MM-DD') from app_user where birthday is not null;
-- tasks_since: when the app was first used (UTC); no tasks are created for dates before it
insert into app_settings (key, value)
select 'tasks_since', to_char(created_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') from app_user;
-- split_items is dropped with app_user: nothing used it any more

-- dropping a column also drops its foreign key and every index or unique constraint that includes it
alter table employer drop column user_id;
alter table municipality drop column user_id;
alter table scenario drop column user_id;
alter table tax_table drop column user_id;
alter table account drop column user_id;
alter table credit drop column user_id;
alter table salary_change drop column user_id;
alter table ledger_entry drop column user_id;
alter table task drop column user_id;
alter table auth_session drop column user_id;
drop table app_user;

alter table municipality add constraint municipality_name_key unique (name);
alter table scenario add constraint scenario_name_key unique (name);
alter table account add constraint account_name_key unique (name);
alter table credit add constraint credit_name_key unique (name);
alter table task add constraint task_kind_year_key unique (kind, year);
-- exactly one base scenario ("Monatsbudget")
create unique index one_base_scenario on scenario (is_base) where is_base;
create index salary_change_date on salary_change (effective_on);
create index ledger_entry_date_id on ledger_entry (entry_date, id);
-- a month is booked at most once per fund, even if two bookings race
create unique index ledger_monthly_once on ledger_entry (fund, entry_date) where kind = 'MONTHLY';

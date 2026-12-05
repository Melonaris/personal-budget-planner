-- A credit belongs to the user instead of one scenario. Scenarios only refer to the credits that are part of them.

alter table credit add column user_id       bigint references app_user (id) on delete cascade;
alter table credit add column interest_from date; -- null: interest from the first draw
alter table credit add column paid_off_on   date; -- marked as paid off by hand

update credit c set user_id = s.user_id from scenario s where s.id = c.scenario_id;

-- active null: the credit follows its dates; true or false: switched on or off by hand
create table scenario_credit (
    scenario_id bigint not null references scenario (id) on delete cascade,
    credit_id   bigint not null references credit (id) on delete cascade,
    active      boolean,
    primary key (scenario_id, credit_id)
);

-- copies that are the same in every value become one credit: the one of the base scenario, else the oldest
create temporary table credit_merge as
select c.id, c.scenario_id, s.is_base, c.active, c.auto_activate, c.repayment_start,
       first_value(c.id) over (partition by c.user_id, c.name, c.yearly_rate, c.repayment_start, c.runtime_months,
                                            c.essential, c.account_id, d.draws
                               order by s.is_base desc, c.id) as keep_id
from credit c
         join scenario s on s.id = c.scenario_id
         cross join lateral (select coalesce(string_agg(draw_date || ':' || amount, ',' order by draw_date, amount), '') as draws
                             from credit_draw where credit_id = c.id) d;

-- The base scenario has no switches any more. A credit that was off there although its repayment has started is
-- not part of it, so the totals stay the same.
insert into scenario_credit (scenario_id, credit_id, active)
select scenario_id, keep_id,
       case when is_base then null when active then true when auto_activate then null else false end
from credit_merge
where not (is_base and not active and not auto_activate
    and date_trunc('month', repayment_start) <= date_trunc('month', current_date));

delete from credit c using credit_merge m where m.id = c.id and m.keep_id <> c.id;
drop table credit_merge;

-- different credits with the same name: all but the first get the name of their scenario
update credit c
set name = left(c.name, 95) || ' (' || left(s.name, 95) || ')'
from scenario s,
     (select c2.id, row_number() over (partition by c2.user_id, c2.name order by s2.is_base desc, c2.id) as n
      from credit c2 join scenario s2 on s2.id = c2.scenario_id) r
where s.id = c.scenario_id and r.id = c.id and r.n > 1;
-- and if that name was taken as well, its number
update credit c
set name = left(c.name, 180) || ' #' || c.id
from (select id, row_number() over (partition by user_id, name order by id) as n from credit) r
where r.id = c.id and r.n > 1;

alter table credit alter column user_id set not null;
alter table credit drop column scenario_id; -- also drops unique (scenario_id, name)
alter table credit drop column active;
alter table credit drop column auto_activate;
alter table credit add constraint credit_user_id_name_key unique (user_id, name);

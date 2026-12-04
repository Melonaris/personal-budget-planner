-- Schema v19: the salary no longer lives in one row per employer and year.
--   * an employer has an entry date, an optional exit date, the start salary and the pay model
--     (13th salary, payments per year, months in which the 13th is paid out);
--   * raises and cuts are dated rows of salary_change (already existing);
--   * deductions (AHV, ALV, NBU, pension fund) are dated versions: valid from a date until the next version.
-- employer_year_settings is converted and dropped.

alter table employer
    add column start_date            date,
    add column end_date              date,
    add column base_gross_monthly    numeric(14, 2) not null default 0,
    add column has_thirteenth_salary boolean        not null default false,
    add column payments_per_year     int            not null default 12,
    add column thirteenth_months     varchar(40);  -- null = spread over all payments, else "6,12" (months 1 to 12)

create table employer_deduction (
    id          bigserial primary key,
    employer_id bigint         not null references employer (id) on delete cascade,
    valid_from  date           not null,
    ahv_rate    numeric(9, 6)  not null,
    alv_rate    numeric(9, 6)  not null,
    nbu_rate    numeric(9, 6)  not null,
    pk_monthly  numeric(14, 2) not null,
    unique (employer_id, valid_from)
);

-- start: 1 January of the first year with settings; the start salary is that year's salary;
-- the pay model comes from the latest year
update employer e
set start_date         = coalesce((select make_date(min(y.year), 1, 1) from employer_year_settings y
                                   where y.employer_id = e.id), current_date),
    base_gross_monthly = coalesce((select y.base_gross_monthly from employer_year_settings y
                                   where y.employer_id = e.id order by y.year limit 1), 0),
    has_thirteenth_salary = coalesce((select y.has_thirteenth_salary from employer_year_settings y
                                      where y.employer_id = e.id order by y.year desc limit 1), false),
    payments_per_year  = coalesce((select y.payments_per_year from employer_year_settings y
                                   where y.employer_id = e.id order by y.year desc limit 1), 12);

-- a log entry on or before the start date is the real start salary: it replaces the yearly value and is removed
-- from the log (the start salary is shown as the first entry of the history)
with first_entry as (
    select distinct on (c.employer_id) c.id, c.employer_id, c.effective_on, c.gross_monthly
    from salary_change c
             join employer e on e.id = c.employer_id
    where c.effective_on <= e.start_date
    order by c.employer_id, c.effective_on, c.id
),
     moved as (
         update employer e
             set start_date = f.effective_on, base_gross_monthly = f.gross_monthly
             from first_entry f
             where f.employer_id = e.id
             returning f.id)
delete from salary_change where id in (select id from moved);

-- every later year in which the salary differs from the year before becomes a raise or a cut on 1 January
insert into salary_change (user_id, employer_id, effective_on, gross_monthly)
select e.user_id, y.employer_id, make_date(y.year, 1, 1), y.base_gross_monthly
from (select s.*, lag(s.base_gross_monthly) over (partition by s.employer_id order by s.year) as previous
      from employer_year_settings s) y
         join employer e on e.id = y.employer_id
where y.previous is not null
  and y.previous <> y.base_gross_monthly
  and not exists (select 1 from salary_change c
                  where c.employer_id = y.employer_id and c.effective_on = make_date(y.year, 1, 1));

-- deductions: the first year, and every later year in which a rate or the pension fund differs from the year before
insert into employer_deduction (employer_id, valid_from, ahv_rate, alv_rate, nbu_rate, pk_monthly)
select y.employer_id, make_date(y.year, 1, 1), y.ahv_rate, y.alv_rate, y.nbu_rate, y.pk_monthly
from (select s.*,
             lag(s.ahv_rate) over w as p_ahv, lag(s.alv_rate) over w as p_alv,
             lag(s.nbu_rate) over w as p_nbu, lag(s.pk_monthly) over w as p_pk
      from employer_year_settings s
          window w as (partition by s.employer_id order by s.year)) y
where y.p_ahv is null
   or y.p_ahv <> y.ahv_rate or y.p_alv <> y.alv_rate or y.p_nbu <> y.nbu_rate or y.p_pk <> y.pk_monthly;

-- the entry date must be the first deduction date (an entry on an earlier log date moved the start date above)
update employer_deduction d
set valid_from = e.start_date
from employer e
where e.id = d.employer_id
  and d.valid_from = (select min(x.valid_from) from employer_deduction x where x.employer_id = d.employer_id)
  and d.valid_from > e.start_date
  and not exists (select 1 from employer_deduction x where x.employer_id = d.employer_id
                  and x.valid_from = e.start_date);

alter table employer
    alter column start_date set not null;

drop table employer_year_settings;

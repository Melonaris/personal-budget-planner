-- Expected savings balances, stage 2: the tax of a year is the income tax (income table) plus the wealth tax
-- (wealth table). Income tables are now fetched at wealth 0, so their profile hash no longer holds the wealth;
-- the tables saved so far stay in use as estimates until they are fetched again.

-- No partner income any more: the household hash is civil status | denomination | children.
-- The old household hash included the partner income, so a scenario that still produces it tells the household.
update tax_table t
set household_hash = encode(sha256(convert_to(
        s.tax_civil_status || '|' || s.tax_denomination || '|' || s.tax_children, 'UTF8')), 'hex')
from scenario s
where t.municipality_id = s.municipality_id
  and t.household_hash = encode(sha256(convert_to(
        s.tax_civil_status || '|' || s.tax_denomination || '|' || s.tax_children || '|'
            || coalesce(trim_scale(s.tax_partner_income)::text, ''), 'UTF8')), 'hex');
alter table scenario drop column tax_partner_income;

-- Wealth tax per municipality, year and household, fetched at income 0: wealth (in steps of CHF 20'000) -> yearly tax.
-- status OK = complete; FETCHING = rows are added step by step.
create table wealth_table (
    id              bigserial primary key,
    municipality_id bigint      not null references municipality (id) on delete cascade,
    year            int         not null,
    household_hash  varchar(64) not null,
    status          varchar(20) not null default 'FETCHING',
    fetched_at      timestamptz,
    last_attempt_at timestamptz,
    failures        int         not null default 0,
    last_error      varchar(200),
    unique (municipality_id, year, household_hash)
);

create table wealth_row (
    wealth_table_id bigint         not null references wealth_table (id) on delete cascade,
    wealth          numeric(14, 2) not null,
    tax             numeric(14, 2) not null,
    primary key (wealth_table_id, wealth)
);

-- Every request that went to the ESTV (location search and calculations), for the limit per hour.
create table estv_request (
    id bigserial primary key,
    at timestamptz not null
);
create index estv_request_at on estv_request (at);

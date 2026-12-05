-- Automatic tax table fetching (ESTV): birthday, yearly override of the investment fund value,
-- progress and retry data on the tax tables.

alter table app_user add column birthday date;

-- Value of the investment fund on 31 Dec of a year, entered by hand (it fluctuates). One per user and year.
create table investment_override (
    user_id bigint         not null references app_user (id) on delete cascade,
    year    int            not null,
    value   numeric(14, 2) not null check (value >= 0),
    primary key (user_id, year)
);

-- household_hash: civil status, denomination, children, partner income. Used to find an estimate.
-- status: OK (complete, used for the calculation) | FETCHING (rows are added step by step)
-- last_attempt_at / failures: for the retry rule of the background job.
alter table tax_table add column household_hash varchar(64);
alter table tax_table add column last_attempt_at timestamptz;
alter table tax_table add column failures int not null default 0;
alter table tax_table add column last_error varchar(200);
create index tax_table_estimate on tax_table (municipality_id, household_hash, status, year);

-- the ESTV location id (TaxLocationID) is kept in municipality.estv_id

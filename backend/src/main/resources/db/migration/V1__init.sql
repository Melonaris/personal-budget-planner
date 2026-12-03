-- Schema v1: users, employers, scenarios with budget groups/items, savings plan, tax tables.
-- Every row that belongs to a person points to app_user, so data of users never mixes.

create table app_user (
    id            bigserial primary key,
    username      varchar(100) not null unique,
    password_hash varchar(100) not null,
    created_at    timestamptz  not null default now()
);

create table employer (
    id      bigserial primary key,
    user_id bigint       not null references app_user (id) on delete cascade,
    name    varchar(200) not null,
    active  boolean      not null default true
);

create table employer_year_settings (
    id                 bigserial primary key,
    employer_id        bigint        not null references employer (id) on delete cascade,
    year               int           not null,
    base_gross_monthly numeric(14, 2) not null,
    has_thirteenth_salary    boolean       not null default false,
    payments_per_year  int           not null default 12,
    ahv_rate           numeric(9, 6) not null,
    alv_rate           numeric(9, 6) not null,
    nbu_rate           numeric(9, 6) not null,
    pk_monthly         numeric(14, 2) not null,
    notes              text,
    unique (employer_id, year)
);

create table municipality (
    id      bigserial primary key,
    user_id bigint       not null references app_user (id) on delete cascade,
    name    varchar(200) not null,
    estv_id varchar(50),
    canton  varchar(5),
    unique (user_id, name)
);

create table scenario (
    id                bigserial primary key,
    user_id           bigint        not null references app_user (id) on delete cascade,
    name              varchar(200)  not null,
    is_base           boolean       not null default false,
    employer_id       bigint        references employer (id) on delete set null,
    year              int           not null,
    municipality_id   bigint        references municipality (id) on delete set null,
    tax_civil_status  varchar(30)   not null default 'LEDIG',
    tax_denomination  varchar(30)   not null default 'KONFESSIONSLOS',
    tax_children      int           not null default 0,
    tax_partner_income numeric(14, 2),
    tax_wealth        numeric(14, 2),
    safety_margin     numeric(6, 4) not null default 0.03,
    homeoffice_days   numeric(4, 1) not null default 0,
    holiday_weeks     numeric(4, 1) not null default 5,
    savings_threshold numeric(6, 4) not null default 0.20,
    pillar3a_yearly   numeric(14, 2) not null default 0,
    emergency_months  int           not null default 6,
    emergency_balance numeric(14, 2) not null default 0,
    unique (user_id, name)
);
-- exactly one base scenario ("Monatsbudget") per user
create unique index one_base_scenario_per_user on scenario (user_id) where is_base;

create table savings_target (
    id             bigserial primary key,
    scenario_id    bigint        not null references scenario (id) on delete cascade,
    name           varchar(200)  not null,
    share          numeric(9, 6) not null,
    emergency_fund boolean       not null default false,
    sort_order     int           not null default 0
);

create table budget_group (
    id          bigserial primary key,
    scenario_id bigint       not null references scenario (id) on delete cascade,
    name        varchar(200) not null,
    active      boolean      not null default true,
    sort_order  int          not null default 0
);

create table budget_item (
    id             bigserial primary key,
    group_id       bigint         not null references budget_group (id) on delete cascade,
    name           varchar(200)   not null,
    amount         numeric(14, 4) not null,
    times_per_year int            not null default 12 check (times_per_year > 0),
    kind           varchar(20)    not null default 'FIXED',
    shared_by      int            not null default 1 check (shared_by >= 1),
    active         boolean        not null default true,
    essential      boolean        not null default false,
    note           text,
    sort_order     int            not null default 0
);

create table tax_table (
    id              bigserial primary key,
    user_id         bigint      not null references app_user (id) on delete cascade,
    municipality_id bigint      not null references municipality (id) on delete cascade,
    year            int         not null,
    profile_hash    varchar(64) not null,
    status          varchar(20) not null default 'OK',
    origin          varchar(10) not null default 'MANUAL',
    fetched_at      timestamptz not null default now(),
    unique (municipality_id, year, profile_hash)
);

create table tax_row (
    id           bigserial primary key,
    tax_table_id bigint         not null references tax_table (id) on delete cascade,
    income       numeric(14, 2) not null,
    tax          numeric(14, 2) not null,
    unique (tax_table_id, income)
);

-- Schema v2: bank accounts (per user) and credits with draws (per scenario).

create table account (
    id      bigserial primary key,
    user_id bigint       not null references app_user (id) on delete cascade,
    name    varchar(200) not null,
    bank    varchar(200),
    kind    varchar(20)  not null check (kind in ('SALARY', 'EXPENSES', 'SAVINGS', 'EMERGENCY', 'INVESTMENT')),
    unique (user_id, name)
);

-- an item or savings target may point to the account its money goes to; deleting the account only clears the link
alter table budget_item    add column account_id bigint references account (id) on delete set null;
alter table savings_target add column account_id bigint references account (id) on delete set null;

create table credit (
    id              bigserial primary key,
    scenario_id     bigint        not null references scenario (id) on delete cascade,
    name            varchar(200)  not null,
    yearly_rate     numeric(9, 6) not null check (yearly_rate >= 0),
    repayment_start date          not null,
    runtime_months  int           not null check (runtime_months > 0),
    active          boolean       not null default false,
    auto_activate   boolean       not null default true,
    essential       boolean       not null default false,
    account_id      bigint        references account (id) on delete set null,
    unique (scenario_id, name)
);

create table credit_draw (
    id        bigserial primary key,
    credit_id bigint         not null references credit (id) on delete cascade,
    draw_date date           not null,
    amount    numeric(14, 2) not null check (amount > 0)
);

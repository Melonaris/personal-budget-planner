-- Schema v4: savings ledger. One history per fund (a savings target of the base scenario, or the pillar 3a).
-- Amounts are signed. Booked monthly amounts are fixed: later budget changes never rewrite them.

create table ledger_entry (
    id         bigserial primary key,
    user_id    bigint         not null references app_user (id) on delete cascade,
    fund       varchar(200)   not null,
    kind       varchar(12)    not null check (kind in ('OPENING', 'MONTHLY', 'DEPOSIT', 'WITHDRAWAL', 'CORRECTION')),
    entry_date date           not null,
    amount     numeric(14, 2) not null,
    note       text,
    caught_up  boolean        not null default false,
    created_at timestamptz    not null default now()
);

create index ledger_entry_user_date on ledger_entry (user_id, entry_date, id);
-- a month is booked at most once per fund, even if two bookings race
create unique index ledger_monthly_once on ledger_entry (user_id, fund, entry_date) where kind = 'MONTHLY';

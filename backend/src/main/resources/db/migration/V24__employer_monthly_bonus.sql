-- An employer can pay a monthly bonus on top of the salary: switched on or off per employer, with dated versions
-- (valid from a date until the next version).

alter table employer
    add column has_monthly_bonus boolean not null default false;

create table employer_bonus (
    id          bigserial primary key,
    employer_id bigint         not null references employer (id) on delete cascade,
    valid_from  date           not null,
    amount      numeric(14, 2) not null check (amount >= 0),
    unique (employer_id, valid_from)
);

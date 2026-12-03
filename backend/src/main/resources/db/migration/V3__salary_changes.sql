-- Schema v3: log of salary changes. A separate record: it never feeds the budget calculation.

create table salary_change (
    id            bigserial primary key,
    user_id       bigint         not null references app_user (id) on delete cascade,
    employer_id   bigint         references employer (id) on delete set null,
    effective_on  date           not null,
    gross_monthly numeric(14, 2) not null check (gross_monthly > 0)
);

create index salary_change_user_date on salary_change (user_id, effective_on);

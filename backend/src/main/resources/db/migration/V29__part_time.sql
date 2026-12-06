-- Schema v29: part-time work. The gross salaries stay what is actually paid; the employment percentage (Pensum)
-- says how much of a full-time job that is. An employer has the starting Pensum (100 by default); a salary change
-- of type PENSUM_INCREASE or PENSUM_REDUCTION sets a new one from its date on (null on every other entry = unchanged).

alter table employer
    add column employment_percent numeric(5, 2) not null default 100
        check (employment_percent > 0 and employment_percent <= 100);

alter table salary_change
    add column employment_percent numeric(5, 2)
        check (employment_percent > 0 and employment_percent <= 100),
    drop constraint salary_change_change_type_check,
    add constraint salary_change_change_type_check
        check (change_type in ('PROMOTION', 'DEMOTION', 'RAISE', 'CUT', 'PENSUM_INCREASE', 'PENSUM_REDUCTION'));

-- Schema v21: a pay cut is a type of its own, next to the raise.

alter table salary_change
    drop constraint salary_change_change_type_check,
    add constraint salary_change_change_type_check
        check (change_type in ('PROMOTION', 'DEMOTION', 'RAISE', 'CUT'));

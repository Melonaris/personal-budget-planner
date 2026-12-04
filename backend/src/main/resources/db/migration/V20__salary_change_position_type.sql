-- Schema v20: a raise or cut can name the position held from then on and the type of the change. Both are optional.

alter table salary_change
    add column position    varchar(100),
    add column change_type varchar(20) check (change_type in ('PROMOTION', 'DEMOTION', 'RAISE'));

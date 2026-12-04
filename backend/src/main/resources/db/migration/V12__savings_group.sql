-- Sparen group: savings positions with a primary/secondary slot and Gebunden/Freiverfuegbar (free).
alter table budget_group add column kind varchar(10) not null default 'NORMAL' check (kind in ('NORMAL', 'SAVINGS'));
alter table budget_item  add column savings_slot varchar(10) check (savings_slot in ('PRIMARY', 'SECONDARY'));
alter table budget_item  add column free boolean not null default false;
-- every scenario gets an empty Sparen group
insert into budget_group (scenario_id, name, active, sort_order, kind) select id, 'Sparen', true, 1000, 'SAVINGS' from scenario;

-- Saeule 3a is now a normal PRIMARY savings position (must-save, paid before everything else).
alter table savings_target alter column monthly_amount type numeric(14, 4);
alter table savings_target drop constraint savings_target_kind_check;
alter table savings_target add constraint savings_target_kind_check check (kind in ('PRIMARY', 'FIXED', 'PERCENT'));

-- the old yearly 3a amount of every scenario becomes a position named "Saeule 3a" (listed first)
insert into savings_target (scenario_id, name, share, emergency_fund, sort_order, kind, monthly_amount)
select id, 'Säule 3a', 0, false, -1, 'PRIMARY', pillar3a_yearly / 12 from scenario where pillar3a_yearly > 0;
update scenario set pillar3a_yearly = 0 where pillar3a_yearly > 0;

-- its ledger balance moves to the new fund name
update ledger_entry set fund = 'Säule 3a' where fund = 'PILLAR3A';

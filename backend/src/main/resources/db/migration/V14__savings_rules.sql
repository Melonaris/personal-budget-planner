-- Savings entries get a rule: FIXED (up to a monthly amount, served first) or PERCENT (share of the rest),
-- an optional limit (CHF or months of essential costs) and an optional start balance.
alter table savings_target add column kind varchar(10) not null default 'PERCENT' check (kind in ('FIXED', 'PERCENT'));
alter table savings_target add column monthly_amount numeric(14, 2) not null default 0;
alter table savings_target add column limit_amount numeric(14, 2);
alter table savings_target add column limit_months int;
alter table savings_target add column start_balance numeric(14, 2);

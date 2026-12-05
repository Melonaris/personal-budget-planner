-- Fixbetrag / Betragsziel are entered like normal positions: an amount and how often it is paid.
alter table savings_target rename column monthly_amount to amount;
alter table savings_target alter column amount type numeric(14, 2) using round(amount, 2);
alter table savings_target add column times_per_year int not null default 12 check (times_per_year in (1, 2, 4, 12));

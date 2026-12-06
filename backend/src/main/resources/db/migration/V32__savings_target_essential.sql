-- a savings position can be marked notwendig (shown in the "Notwendige" view); per scenario
alter table savings_target add column essential boolean not null default false;

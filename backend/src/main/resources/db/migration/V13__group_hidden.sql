-- The Sparen group always exists but can be hidden (only while it has no positions).
alter table budget_group add column hidden boolean not null default false;

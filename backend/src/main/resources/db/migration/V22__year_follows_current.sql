-- A scenario either follows the current year or keeps a fixed one (the year column).
alter table scenario add column year_follows_current boolean not null default false;
-- "Monatsbudget" follows the current year from now on, unless it was set to a later one.
update scenario set year_follows_current = true where is_base and year <= extract(year from current_date);

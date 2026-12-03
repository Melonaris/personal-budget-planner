-- Tax tables are now keyed by the yearly NET income (before: gross). Existing tables hold gross steps, so they
-- must not be used for the new lookup. They are kept (status GROSS, never used) instead of being deleted;
-- the app fetches new net-keyed tables, or the table can be imported again by hand.

update tax_table set status = 'GROSS' where status in ('OK', 'FETCHING');

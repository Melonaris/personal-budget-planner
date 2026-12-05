-- Whether budget items can be split between several people (the "Aufgeteilt auf" field).
alter table app_user add column split_items boolean not null default false;

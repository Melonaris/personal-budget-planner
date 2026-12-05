-- percentage position that takes the rounding rest of the split
alter table savings_target add column rounding_sink boolean not null default false;

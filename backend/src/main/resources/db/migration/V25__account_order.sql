-- Accounts can be put in any order. Existing ones keep the order they were listed in so far (by name).
alter table account add column sort_order int not null default 0;
update account a set sort_order = o.pos
from (select id, row_number() over (partition by user_id order by name, id) - 1 as pos from account) o
where a.id = o.id;

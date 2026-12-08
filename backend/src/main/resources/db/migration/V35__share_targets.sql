-- Target shares: a group or a position can have a target share (whole percent) of a base, at least or at most.
-- The Sparen group's target replaces the scenario's savings threshold.
create table share_target (
    id       bigserial primary key,
    group_id bigint unique references budget_group (id) on delete cascade,
    item_id  bigint unique references budget_item (id) on delete cascade,
    percent  int         not null check (percent between 0 and 999),
    base     varchar(15) not null check (base in ('NECESSARY', 'NET_AFTER_TAX', 'NET', 'GROSS')),
    mode     varchar(10) not null check (mode in ('AT_LEAST', 'AT_MOST')),
    pill     varchar(10) not null check (pill in ('ALWAYS', 'WARNINGS')),
    -- a target belongs to exactly one group or one position
    check ((group_id is null) <> (item_id is null))
);

-- every budget keeps its savings threshold, now as the Sparen target: at least that share of net after taxes, pill always
insert into share_target (group_id, percent, base, mode, pill)
select g.id, round(s.savings_threshold * 100), 'NET_AFTER_TAX', 'AT_LEAST', 'ALWAYS'
from budget_group g join scenario s on s.id = g.scenario_id
where g.kind = 'SAVINGS';

alter table scenario drop column savings_threshold;

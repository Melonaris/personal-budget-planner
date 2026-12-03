-- A scenario can have more than one job at the same time. scenario.employer_id stays the main job;
-- every further job is one row here. The salary, rates and PK come from employer_year_settings (scenario year).
create table scenario_extra_job (
    scenario_id bigint not null references scenario (id) on delete cascade,
    employer_id bigint not null references employer (id) on delete cascade,
    sort_order  int    not null default 0,
    primary key (scenario_id, employer_id)
);

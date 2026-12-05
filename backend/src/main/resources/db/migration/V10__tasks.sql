-- To-do tasks the app creates for a user (for example the year-end check on 31 December).
-- One task per user, kind and year; done_at set = done. Rows are never created twice (unique key).

create table task (
    id      bigserial primary key,
    user_id bigint      not null references app_user (id) on delete cascade,
    kind    varchar(40) not null,
    year    int         not null,
    due_on  date        not null,
    done_at timestamptz,
    unique (user_id, kind, year)
);

-- Password-only login: the password hash comes from the setting APP_PASSWORD_HASH, sessions live in the database.
-- app_user and its ids stay as they are: everything a person owns points to them.

create table auth_session (
    token_hash varchar(64) primary key,   -- hex SHA-256 of the cookie's token; the token itself is never stored
    user_id    bigint      not null references app_user (id) on delete cascade,
    created_at timestamptz not null,
    expires_at timestamptz not null
);

-- No longer read or written. Existing hashes are kept, so the previous version still works after a rollback.
alter table app_user alter column password_hash drop not null;

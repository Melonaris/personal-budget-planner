-- 4.0.0 moved the login to the SSO service: the sessions of the old password login are not used any more.
drop table if exists auth_session;

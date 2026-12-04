-- An account is just a name and an optional bank: the type (salary, expenses, ...) was never used.
alter table account drop column kind;

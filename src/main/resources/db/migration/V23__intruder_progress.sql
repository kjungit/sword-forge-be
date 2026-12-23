-- 침입자 (plan/04): idle seconds toward the next intruder roll.
alter table idle_income_states add column intruder_progress_seconds bigint not null default 0;

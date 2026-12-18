-- 봉인석 균열 (plan/04): progress toward the next break in 1/1000 s at speed 1.
alter table idle_income_states add column stone_progress_milli bigint not null default 0;

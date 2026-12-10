-- 사냥터 (plan/04): the chosen region, and material progress in 1/1000 s (rates are no longer whole seconds).
alter table idle_income_states add column region int not null default 1;
alter table idle_income_states add column material_progress_milli bigint not null default 0;
update idle_income_states set material_progress_milli = material_progress_seconds * 1000;

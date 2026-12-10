-- Idle claims also give the region's material (2026-12-08): seconds toward the next one carry over.
alter table idle_income_states add column if not exists material_progress_seconds bigint not null default 0;

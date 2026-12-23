-- Gold reaches the trillions (plan/08 골드 성장 곡선), past the int range.
-- Materials (with gold) live in player_saves.materials_json, so only the log amounts need wider columns.
alter table economy_transaction_logs alter column amount type bigint;
alter table economy_transaction_logs alter column balance_after type bigint;
alter table reward_grant_logs alter column amount type bigint;

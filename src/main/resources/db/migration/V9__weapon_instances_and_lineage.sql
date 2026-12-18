-- Per-sword instances and lineage ids (see .docs/unity-transition/plan/07).
-- Existing saves keep weapon_inventory_json; PlayerSaveService expands it into instances
-- the first time the save is read (weapons_json is empty until then).
alter table player_saves
    add column if not exists weapons_json text not null default '';

alter table player_saves
    add column if not exists equipped_instance_id bigint not null default 0;

alter table player_saves
    add column if not exists next_instance_id bigint not null default 1;

alter table player_saves
    add column if not exists unlocked_lineages_json text not null default '[]';

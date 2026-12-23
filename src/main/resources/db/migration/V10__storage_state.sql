-- Sword storage expansions (base 30; ads, missions/codex, purchase). See StorageCapacityService.
alter table player_saves
    add column if not exists storage_json text not null default '{}';

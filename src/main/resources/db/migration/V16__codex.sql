-- 도감 (plan/02): sword × form cells the player has obtained, and claimed lineage milestones.
create table if not exists codex_entries (
    entry_key varchar(240) primary key,
    user_id varchar(128) not null,
    weapon_id varchar(64) not null,
    form varchar(16) not null,
    first_at timestamp not null,
    claimed boolean not null default false
);

create index if not exists idx_codex_entries_user on codex_entries (user_id);

create table if not exists codex_milestones (
    milestone_key varchar(200) primary key,
    user_id varchar(128) not null,
    milestone_id varchar(48) not null,
    claimed_at timestamp not null
);

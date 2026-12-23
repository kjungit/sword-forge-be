-- 레이드 (plan/04): battle sessions, per-boss records, daily entries (05:00 KST).
create table if not exists raid_sessions (
    session_id varchar(36) primary key,
    user_id varchar(128) not null,
    boss_id varchar(32) not null,
    seed bigint not null,
    start_stage int not null,
    created_at timestamp not null,
    finished_at timestamp,
    details_json text not null default '{}',
    version bigint not null default 0
);

create index if not exists idx_raid_sessions_user on raid_sessions (user_id, created_at desc);

create table if not exists raid_records (
    record_key varchar(170) primary key,
    user_id varchar(128) not null,
    boss_id varchar(32) not null,
    highest_cleared int not null default 0,
    best_stage int not null default 0,
    best_chests int not null default 0,
    version bigint not null default 0
);

create table if not exists raid_entries (
    user_id varchar(128) primary key,
    day_key date not null,
    used int not null default 0,
    version bigint not null default 0
);

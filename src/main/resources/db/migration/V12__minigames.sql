-- Minigames (plan/09 5장): one row per started session, one row per player and game (daily rewards, best score).
create table if not exists minigame_sessions (
    session_id varchar(36) primary key,
    user_id varchar(128) not null,
    game_id varchar(32) not null,
    seed bigint not null,
    created_at timestamp not null,
    finished_at timestamp,
    server_score int,
    client_score int,
    grade varchar(2),
    practice boolean not null default false,
    rewarded boolean not null default false,
    details_json text not null default '{}',
    version bigint not null default 0
);

create index if not exists idx_minigame_sessions_user_created
    on minigame_sessions (user_id, created_at desc);

create table if not exists minigame_records (
    record_key varchar(170) primary key,
    user_id varchar(128) not null,
    game_id varchar(32) not null,
    day_key date not null,
    rewarded_today int not null default 0,
    best_score int not null default 0,
    version bigint not null default 0
);

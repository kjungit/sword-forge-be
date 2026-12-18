-- 형태 등급 (plan/02): account pity counters and every form roll.
create table if not exists form_pity_states (
    user_id varchar(128) primary key,
    since_grand int not null default 0,
    since_relic int not null default 0,
    version bigint not null default 0
);

create table if not exists form_roll_logs (
    roll_id varchar(36) primary key,
    user_id varchar(128) not null,
    weapon_id varchar(64) not null,
    form varchar(16) not null,
    source varchar(32) not null,
    pity boolean not null default false,
    created_at timestamp not null
);

create index if not exists idx_form_roll_logs_user on form_roll_logs (user_id, created_at desc);

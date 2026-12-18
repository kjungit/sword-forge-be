-- 검혼 정수 (plan/03): one option line kept from a destroyed sword, grafted later with 검혼 이식서.
create table if not exists sword_essences (
    essence_id varchar(36) primary key,
    user_id varchar(128) not null,
    option_id varchar(32) not null,
    roll double precision not null,
    level int not null,
    grade varchar(16) not null,
    source_weapon_id varchar(64) not null,
    created_at timestamp not null
);

create index if not exists idx_sword_essences_user on sword_essences (user_id, created_at);

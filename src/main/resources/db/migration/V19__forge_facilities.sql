-- 대장간 시설 (plan/05): one row per player and facility once upgraded past Lv 1.
create table if not exists forge_facilities (
    facility_key varchar(170) primary key,
    user_id varchar(128) not null,
    facility_id varchar(32) not null,
    level int not null default 1,
    version bigint not null default 0
);

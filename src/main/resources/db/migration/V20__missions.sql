-- 미션·출석: claimed mission rewards per period, and attendance days.
create table if not exists mission_claims (
    claim_key varchar(240) primary key,
    user_id varchar(128) not null,
    mission_id varchar(48) not null,
    period_key varchar(16) not null,
    claimed_at timestamp not null
);

create table if not exists attendance_states (
    user_id varchar(128) primary key,
    days int not null default 0,
    last_day date,
    version bigint not null default 0
);

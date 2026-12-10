-- 로그인 (출시 전): guest accounts and refresh tokens. Google/Apple subjects are linked later.
create table if not exists player_accounts (
    user_id varchar(128) primary key,
    provider varchar(16) not null,
    device_hash varchar(64),
    google_subject varchar(255),
    apple_subject varchar(255),
    created_at timestamp not null,
    last_login_at timestamp not null
);

create table if not exists refresh_tokens (
    token_hash varchar(64) primary key,
    user_id varchar(128) not null,
    expires_at timestamp not null,
    revoked boolean not null default false,
    created_at timestamp not null
);

create index if not exists idx_refresh_tokens_user on refresh_tokens (user_id);

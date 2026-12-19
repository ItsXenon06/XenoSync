-- Plans & quotas (created before users for FK)
CREATE TABLE plan_limits (
                             plan                      text    NOT NULL,
                             max_projects              integer NOT NULL,
                             max_concurrent_workspaces integer NOT NULL,
                             monthly_workspace_seconds bigint  NOT NULL,
                             max_storage_bytes         bigint  NOT NULL,
                             max_project_bytes         bigint  NOT NULL,
                             max_file_bytes            bigint  NOT NULL,
                             max_file_count            integer NOT NULL,
                             max_secrets_per_project   integer NOT NULL,
                             max_run_seconds           integer NOT NULL,
                             workspace_cpu_millis      integer NOT NULL,
                             workspace_memory_mb       integer NOT NULL,

                             CONSTRAINT pk_plan_limits PRIMARY KEY (plan),
                             CONSTRAINT ck_plan_limits_plan_len CHECK (char_length(plan) <= 20)
);

CREATE TABLE reserved_usernames (
                                    name citext NOT NULL,

                                    CONSTRAINT pk_reserved_usernames PRIMARY KEY (name)
);

CREATE TABLE users (
                       id                uuid        NOT NULL DEFAULT gen_random_uuid(),
                       email             citext      NOT NULL,
                       email_verified_at timestamptz NULL,
                       username          citext      NOT NULL,
                       display_name      text        NOT NULL,
                       avatar_url        text        NULL,
                       role              text        NOT NULL DEFAULT 'USER',
                       status            text        NOT NULL DEFAULT 'ACTIVE',
                       suspended_reason  text        NULL,
                       tos_accepted_at   timestamptz NULL,
                       tos_version       text        NULL,
                       plan              text        NOT NULL DEFAULT 'FREE',
                       created_at        timestamptz NOT NULL DEFAULT now(),
                       updated_at        timestamptz NOT NULL DEFAULT now(),
                       last_seen_at      timestamptz NULL,
                       deleted_at        timestamptz NULL,

                       CONSTRAINT pk_users PRIMARY KEY (id),
                       CONSTRAINT uq_users_email UNIQUE (email),
                       CONSTRAINT uq_users_username UNIQUE (username),
                       CONSTRAINT fk_users_plan FOREIGN KEY (plan) REFERENCES plan_limits (plan),

                       CONSTRAINT ck_users_email_len CHECK (char_length(email::text) <= 254),
                       CONSTRAINT ck_users_username_fmt CHECK (username ~ '^[A-Za-z0-9][A-Za-z0-9_-]{2,31}$'),
    CONSTRAINT ck_users_display_name_len CHECK (char_length(display_name) <= 80),
    CONSTRAINT ck_users_avatar_url_len CHECK (avatar_url IS NULL OR char_length(avatar_url) <= 500),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN')),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    CONSTRAINT ck_users_suspended_reason_len CHECK (suspended_reason IS NULL OR char_length(suspended_reason) <= 500),
    CONSTRAINT ck_users_tos_version_len CHECK (tos_version IS NULL OR char_length(tos_version) <= 20),
    CONSTRAINT ck_users_deleted_consistency CHECK ((status = 'DELETED') = (deleted_at IS NOT NULL))
);

CREATE INDEX idx_users_status ON users (status) WHERE status <> 'ACTIVE';

CREATE TRIGGER trg_users_updated_at
    BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE auth_identities (
                                 id                      uuid        NOT NULL DEFAULT gen_random_uuid(),
                                 user_id                 uuid        NOT NULL,
                                 provider                text        NOT NULL,
                                 provider_user_id        text        NOT NULL,
                                 provider_email          citext      NULL,
                                 provider_email_verified boolean     NOT NULL DEFAULT false,
                                 created_at              timestamptz NOT NULL DEFAULT now(),
                                 last_login_at           timestamptz NOT NULL DEFAULT now(),

                                 CONSTRAINT pk_auth_identities PRIMARY KEY (id),
                                 CONSTRAINT fk_auth_identities_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
                                 CONSTRAINT uq_auth_identities_provider_user UNIQUE (provider, provider_user_id),
                                 CONSTRAINT uq_auth_identities_user_provider UNIQUE (user_id, provider),

                                 CONSTRAINT ck_auth_identities_provider CHECK (provider IN ('GOOGLE', 'GITHUB')),
                                 CONSTRAINT ck_auth_identities_provider_user_id_len CHECK (char_length(provider_user_id) <= 100),
                                 CONSTRAINT ck_auth_identities_provider_email_len CHECK (provider_email IS NULL OR char_length(provider_email::text) <= 254)
);

CREATE INDEX idx_auth_identities_user_id ON auth_identities (user_id);

CREATE TABLE password_credentials (
                                      user_id         uuid        NOT NULL,
                                      password_hash   text        NOT NULL,
                                      failed_attempts smallint    NOT NULL DEFAULT 0,
                                      locked_until    timestamptz NULL,
                                      updated_at      timestamptz NOT NULL DEFAULT now(),

                                      CONSTRAINT pk_password_credentials PRIMARY KEY (user_id),
                                      CONSTRAINT fk_password_credentials_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
                                      CONSTRAINT ck_password_credentials_hash_len CHECK (char_length(password_hash) <= 255)
);

CREATE TRIGGER trg_password_credentials_updated_at
    BEFORE UPDATE ON password_credentials
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE refresh_tokens (
                                id          uuid        NOT NULL DEFAULT gen_random_uuid(),
                                user_id     uuid        NOT NULL,
                                family_id   uuid        NOT NULL,
                                token_hash  bytea       NOT NULL,
                                expires_at  timestamptz NOT NULL,
                                revoked_at  timestamptz NULL,
                                replaced_by uuid        NULL,
                                user_agent  text        NULL,
                                ip          inet        NULL,
                                created_at  timestamptz NOT NULL DEFAULT now(),

                                CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
                                CONSTRAINT uq_refresh_tokens_token_hash UNIQUE (token_hash),
                                CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
                                CONSTRAINT fk_refresh_tokens_replaced_by FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL,

                                CONSTRAINT ck_refresh_tokens_hash_len CHECK (octet_length(token_hash) = 32),
                                CONSTRAINT ck_refresh_tokens_user_agent_len CHECK (user_agent IS NULL OR char_length(user_agent) <= 300)
);

CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_family_id ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);

CREATE TABLE email_tokens (
                              id         uuid        NOT NULL DEFAULT gen_random_uuid(),
                              user_id    uuid        NOT NULL,
                              purpose    text        NOT NULL,
                              email      citext      NOT NULL,
                              token_hash bytea       NOT NULL,
                              expires_at timestamptz NOT NULL,
                              used_at    timestamptz NULL,
                              created_at timestamptz NOT NULL DEFAULT now(),

                              CONSTRAINT pk_email_tokens PRIMARY KEY (id),
                              CONSTRAINT uq_email_tokens_token_hash UNIQUE (token_hash),
                              CONSTRAINT fk_email_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,

                              CONSTRAINT ck_email_tokens_purpose CHECK (purpose IN ('VERIFY_EMAIL', 'RESET_PASSWORD')),
                              CONSTRAINT ck_email_tokens_hash_len CHECK (octet_length(token_hash) = 32)
);

CREATE INDEX idx_email_tokens_user_purpose ON email_tokens (user_id, purpose);

CREATE TABLE user_settings (
                               user_id       uuid        NOT NULL,
                               editor        jsonb       NOT NULL DEFAULT '{}'::jsonb,
                               notifications jsonb       NOT NULL DEFAULT '{}'::jsonb,
                               updated_at    timestamptz NOT NULL DEFAULT now(),

                               CONSTRAINT pk_user_settings PRIMARY KEY (user_id),
                               CONSTRAINT fk_user_settings_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,

                               CONSTRAINT ck_user_settings_editor_size CHECK (octet_length(editor::text) <= 8192),
                               CONSTRAINT ck_user_settings_notifications_size CHECK (octet_length(notifications::text) <= 4096)
);

CREATE TRIGGER trg_user_settings_updated_at
    BEFORE UPDATE ON user_settings
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- P3
CREATE TABLE github_connections (
                                    user_id          uuid        NOT NULL,
                                    github_user_id   bigint      NOT NULL,
                                    access_token_enc bytea       NOT NULL,
                                    enc_key_version  smallint    NOT NULL,
                                    scopes           text        NOT NULL,
                                    created_at       timestamptz NOT NULL DEFAULT now(),
                                    updated_at       timestamptz NOT NULL DEFAULT now(),
                                    revoked_at       timestamptz NULL,

                                    CONSTRAINT pk_github_connections PRIMARY KEY (user_id),
                                    CONSTRAINT fk_github_connections_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,

                                    CONSTRAINT ck_github_connections_token_size CHECK (octet_length(access_token_enc) <= 1024),
                                    CONSTRAINT ck_github_connections_scopes_len CHECK (char_length(scopes) <= 200)
);

CREATE TRIGGER trg_github_connections_updated_at
    BEFORE UPDATE ON github_connections
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- P2
CREATE TABLE friendships (
                             id           uuid        NOT NULL DEFAULT gen_random_uuid(),
                             user_low_id  uuid        NOT NULL,
                             user_high_id uuid        NOT NULL,
                             requested_by uuid        NOT NULL,
                             status       text        NOT NULL,
                             blocked_by   uuid        NULL,
                             created_at   timestamptz NOT NULL DEFAULT now(),
                             updated_at   timestamptz NOT NULL DEFAULT now(),
                             responded_at timestamptz NULL,

                             CONSTRAINT pk_friendships PRIMARY KEY (id),
                             CONSTRAINT uq_friendships_pair UNIQUE (user_low_id, user_high_id),
                             CONSTRAINT fk_friendships_user_low FOREIGN KEY (user_low_id) REFERENCES users (id) ON DELETE CASCADE,
                             CONSTRAINT fk_friendships_user_high FOREIGN KEY (user_high_id) REFERENCES users (id) ON DELETE CASCADE,
                             CONSTRAINT fk_friendships_requested_by FOREIGN KEY (requested_by) REFERENCES users (id),
                             CONSTRAINT fk_friendships_blocked_by FOREIGN KEY (blocked_by) REFERENCES users (id),

                             CONSTRAINT ck_friendships_pair_order CHECK (user_low_id < user_high_id),
                             CONSTRAINT ck_friendships_requested_by CHECK (requested_by IN (user_low_id, user_high_id)),
                             CONSTRAINT ck_friendships_status CHECK (status IN ('PENDING', 'ACCEPTED', 'BLOCKED')),
                             CONSTRAINT ck_friendships_blocked_consistency CHECK ((status = 'BLOCKED') = (blocked_by IS NOT NULL))
);

CREATE INDEX idx_friendships_low_status ON friendships (user_low_id, status);
CREATE INDEX idx_friendships_high_status ON friendships (user_high_id, status);

CREATE TRIGGER trg_friendships_updated_at
    BEFORE UPDATE ON friendships
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE usage_records (
                               user_id           uuid        NOT NULL,
                               period            date        NOT NULL,
                               workspace_seconds bigint      NOT NULL DEFAULT 0,
                               run_seconds       bigint      NOT NULL DEFAULT 0,
                               runs_count        integer     NOT NULL DEFAULT 0,
                               storage_bytes     bigint      NOT NULL DEFAULT 0,
                               updated_at        timestamptz NOT NULL DEFAULT now(),

                               CONSTRAINT pk_usage_records PRIMARY KEY (user_id, period),
                               CONSTRAINT fk_usage_records_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TRIGGER trg_usage_records_updated_at
    BEFORE UPDATE ON usage_records
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
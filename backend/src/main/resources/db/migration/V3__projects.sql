CREATE TABLE templates (
                           id                 uuid        NOT NULL DEFAULT gen_random_uuid(),
                           slug               text        NOT NULL,
                           name               text        NOT NULL,
                           framework          text        NOT NULL,
                           description        text        NULL,
                           image_ref          text        NOT NULL,
                           starter_s3_key     text        NOT NULL,
                           default_run_config jsonb       NOT NULL DEFAULT '{}'::jsonb,
                           default_db_engine  text        NOT NULL DEFAULT 'NONE',
                           active             boolean     NOT NULL DEFAULT true,
                           sort_order         integer     NOT NULL DEFAULT 0,
                           created_at         timestamptz NOT NULL DEFAULT now(),
                           updated_at         timestamptz NOT NULL DEFAULT now(),

                           CONSTRAINT pk_templates PRIMARY KEY (id),
                           CONSTRAINT uq_templates_slug UNIQUE (slug),

                           CONSTRAINT ck_templates_slug_len CHECK (char_length(slug) <= 50),
                           CONSTRAINT ck_templates_name_len CHECK (char_length(name) <= 100),
                           CONSTRAINT ck_templates_framework_len CHECK (char_length(framework) <= 50),
                           CONSTRAINT ck_templates_description_len CHECK (description IS NULL OR char_length(description) <= 500),
                           CONSTRAINT ck_templates_image_ref_len CHECK (char_length(image_ref) <= 300),
                           CONSTRAINT ck_templates_starter_s3_key_len CHECK (char_length(starter_s3_key) <= 500),
                           CONSTRAINT ck_templates_run_config_size CHECK (octet_length(default_run_config::text) <= 16384),
                           CONSTRAINT ck_templates_default_db_engine CHECK (default_db_engine IN ('NONE', 'H2', 'SQLITE', 'POSTGRES', 'MYSQL', 'REDIS', 'MONGO'))
);

CREATE TRIGGER trg_templates_updated_at
    BEFORE UPDATE ON templates
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE projects (
                          id             uuid        NOT NULL DEFAULT gen_random_uuid(),
                          owner_id       uuid        NOT NULL,
                          name           citext      NOT NULL,
                          description    text        NULL,
                          template_id    uuid        NULL,
                          repo_url       text        NULL,
                          repo_branch    text        NULL,
                          repo_status    text        NOT NULL DEFAULT 'NONE',
                          db_engine      text        NOT NULL DEFAULT 'NONE',
                          run_config     jsonb       NOT NULL DEFAULT '{}'::jsonb,
                          visibility     text        NOT NULL DEFAULT 'PRIVATE',
                          issue_counter  integer     NOT NULL DEFAULT 0,
                          last_active_at timestamptz NOT NULL DEFAULT now(),
                          archived_at    timestamptz NULL,
                          deleted_at     timestamptz NULL,
                          deleted_by     uuid        NULL,
                          purge_after    timestamptz NULL,
                          frozen_at      timestamptz NULL,
                          frozen_by      uuid        NULL,
                          frozen_reason  text        NULL,
                          created_at     timestamptz NOT NULL DEFAULT now(),
                          updated_at     timestamptz NOT NULL DEFAULT now(),

                          CONSTRAINT pk_projects PRIMARY KEY (id),
                          CONSTRAINT uq_projects_owner_name UNIQUE (owner_id, name),
                          CONSTRAINT fk_projects_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE RESTRICT,
                          CONSTRAINT fk_projects_template FOREIGN KEY (template_id) REFERENCES templates (id) ON DELETE RESTRICT,
                          CONSTRAINT fk_projects_deleted_by FOREIGN KEY (deleted_by) REFERENCES users (id) ON DELETE SET NULL,
                          CONSTRAINT fk_projects_frozen_by FOREIGN KEY (frozen_by) REFERENCES users (id) ON DELETE SET NULL,

                          CONSTRAINT ck_projects_name_fmt CHECK (name ~ '^[A-Za-z0-9._-]{1,100}$'),
    CONSTRAINT ck_projects_description_len CHECK (description IS NULL OR char_length(description) <= 500),
    CONSTRAINT ck_projects_repo_url_len CHECK (repo_url IS NULL OR char_length(repo_url) <= 300),
    CONSTRAINT ck_projects_repo_branch_len CHECK (repo_branch IS NULL OR char_length(repo_branch) <= 255),
    CONSTRAINT ck_projects_repo_status CHECK (repo_status IN ('NONE', 'LINKED', 'UNLINKED')),
    CONSTRAINT ck_projects_db_engine CHECK (db_engine IN ('NONE', 'H2', 'SQLITE', 'POSTGRES', 'MYSQL', 'REDIS', 'MONGO')),
    CONSTRAINT ck_projects_run_config_size CHECK (octet_length(run_config::text) <= 16384),
    CONSTRAINT ck_projects_visibility CHECK (visibility IN ('PRIVATE')),
    CONSTRAINT ck_projects_frozen_reason_len CHECK (frozen_reason IS NULL OR char_length(frozen_reason) <= 500),
    CONSTRAINT ck_projects_deleted_purge CHECK ((deleted_at IS NULL) = (purge_after IS NULL)),
    CONSTRAINT ck_projects_repo_consistency CHECK ((repo_url IS NULL) = (repo_status = 'NONE')),
    CONSTRAINT ck_projects_frozen_reason_req CHECK (frozen_at IS NULL OR frozen_reason IS NOT NULL)
);

CREATE INDEX idx_projects_owner_active ON projects (owner_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_projects_purge_after ON projects (purge_after) WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_projects_last_active_at ON projects (last_active_at);

CREATE TRIGGER trg_projects_updated_at
    BEFORE UPDATE ON projects
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE project_members (
                                 project_id uuid        NOT NULL,
                                 user_id    uuid        NOT NULL,
                                 role       text        NOT NULL,
                                 invited_by uuid        NULL,
                                 created_at timestamptz NOT NULL DEFAULT now(),

                                 CONSTRAINT pk_project_members PRIMARY KEY (project_id, user_id),
                                 CONSTRAINT fk_project_members_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                                 CONSTRAINT fk_project_members_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
                                 CONSTRAINT fk_project_members_invited_by FOREIGN KEY (invited_by) REFERENCES users (id) ON DELETE SET NULL,

                                 CONSTRAINT ck_project_members_role CHECK (role IN ('OWNER', 'EDITOR', 'VIEWER'))
);

CREATE UNIQUE INDEX uq_project_members_single_owner ON project_members (project_id) WHERE role = 'OWNER';
CREATE INDEX idx_project_members_user_id ON project_members (user_id);

CREATE TABLE project_invites (
                                 id         uuid        NOT NULL DEFAULT gen_random_uuid(),
                                 project_id uuid        NOT NULL,
                                 token_hash bytea       NOT NULL,
                                 role       text        NOT NULL,
                                 created_by uuid        NULL,
                                 expires_at timestamptz NOT NULL DEFAULT (now() + interval '7 days'),
                                 max_uses   integer     NULL,
                                 use_count  integer     NOT NULL DEFAULT 0,
                                 revoked_at timestamptz NULL,
                                 created_at timestamptz NOT NULL DEFAULT now(),

                                 CONSTRAINT pk_project_invites PRIMARY KEY (id),
                                 CONSTRAINT uq_project_invites_token_hash UNIQUE (token_hash),
                                 CONSTRAINT fk_project_invites_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                                 CONSTRAINT fk_project_invites_created_by FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,

                                 CONSTRAINT ck_project_invites_hash_len CHECK (octet_length(token_hash) = 32),
                                 CONSTRAINT ck_project_invites_role CHECK (role IN ('EDITOR', 'VIEWER')),
                                 CONSTRAINT ck_project_invites_max_uses CHECK (max_uses IS NULL OR max_uses > 0),
                                 CONSTRAINT ck_project_invites_use_count CHECK (max_uses IS NULL OR use_count <= max_uses)
);

CREATE INDEX idx_project_invites_project_id ON project_invites (project_id);

CREATE TABLE project_invite_uses (
                                     invite_id uuid        NOT NULL,
                                     user_id   uuid        NOT NULL,
                                     used_at   timestamptz NOT NULL DEFAULT now(),

                                     CONSTRAINT pk_project_invite_uses PRIMARY KEY (invite_id, user_id),
                                     CONSTRAINT fk_project_invite_uses_invite FOREIGN KEY (invite_id) REFERENCES project_invites (id) ON DELETE CASCADE,
                                     CONSTRAINT fk_project_invite_uses_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE project_secrets (
                                 id              uuid        NOT NULL DEFAULT gen_random_uuid(),
                                 project_id      uuid        NOT NULL,
                                 key             text        NOT NULL,
                                 value_enc       bytea       NOT NULL,
                                 enc_key_version smallint    NOT NULL,
                                 created_by      uuid        NULL,
                                 created_at      timestamptz NOT NULL DEFAULT now(),
                                 updated_at      timestamptz NOT NULL DEFAULT now(),

                                 CONSTRAINT pk_project_secrets PRIMARY KEY (id),
                                 CONSTRAINT uq_project_secrets_project_key UNIQUE (project_id, key),
                                 CONSTRAINT fk_project_secrets_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                                 CONSTRAINT fk_project_secrets_created_by FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,

                                 CONSTRAINT ck_project_secrets_key_len CHECK (char_length(key) <= 100),
                                 CONSTRAINT ck_project_secrets_key_fmt CHECK (key ~ '^[A-Z_][A-Z0-9_]*$'),
    CONSTRAINT ck_project_secrets_value_size CHECK (octet_length(value_enc) <= 8192)
);

CREATE TRIGGER trg_project_secrets_updated_at
    BEFORE UPDATE ON project_secrets
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- P2
CREATE TABLE project_transfers (
                                   id           uuid        NOT NULL DEFAULT gen_random_uuid(),
                                   project_id   uuid        NOT NULL,
                                   from_user_id uuid        NOT NULL,
                                   to_user_id   uuid        NOT NULL,
                                   status       text        NOT NULL,
                                   expires_at   timestamptz NOT NULL,
                                   created_at   timestamptz NOT NULL DEFAULT now(),
                                   resolved_at  timestamptz NULL,

                                   CONSTRAINT pk_project_transfers PRIMARY KEY (id),
                                   CONSTRAINT fk_project_transfers_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                                   CONSTRAINT fk_project_transfers_from_user FOREIGN KEY (from_user_id) REFERENCES users (id),
                                   CONSTRAINT fk_project_transfers_to_user FOREIGN KEY (to_user_id) REFERENCES users (id),

                                   CONSTRAINT ck_project_transfers_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EXPIRED'))
);

CREATE UNIQUE INDEX uq_project_transfers_pending ON project_transfers (project_id) WHERE status = 'PENDING';
CREATE TABLE workspaces (
                            project_id         uuid        NOT NULL,
                            state              text        NOT NULL DEFAULT 'STOPPED',
                            container_ref      text        NULL,
                            host               text        NULL,
                            agent_port         integer     NULL,
                            image_ref          text        NULL,
                            agent_token_hash   bytea       NULL,
                            started_at         timestamptz NULL,
                            stopped_at         timestamptz NULL,
                            last_heartbeat_at  timestamptz NULL,
                            last_activity_at   timestamptz NULL,
                            stop_reason        text        NULL,
                            active_run_id      uuid        NULL,
                            terminal_driver_id uuid        NULL,
                            last_error         text        NULL,
                            version            bigint      NOT NULL DEFAULT 0,
                            updated_at         timestamptz NOT NULL DEFAULT now(),

                            CONSTRAINT pk_workspaces PRIMARY KEY (project_id),
                            CONSTRAINT fk_workspaces_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                            CONSTRAINT fk_workspaces_terminal_driver FOREIGN KEY (terminal_driver_id) REFERENCES users (id) ON DELETE SET NULL,

                            CONSTRAINT ck_workspaces_state CHECK (state IN ('STOPPED', 'STARTING', 'RUNNING', 'STOPPING', 'FAILED')),
                            CONSTRAINT ck_workspaces_container_ref_len CHECK (container_ref IS NULL OR char_length(container_ref) <= 200),
                            CONSTRAINT ck_workspaces_host_len CHECK (host IS NULL OR char_length(host) <= 255),
                            CONSTRAINT ck_workspaces_image_ref_len CHECK (image_ref IS NULL OR char_length(image_ref) <= 300),
                            CONSTRAINT ck_workspaces_agent_token_hash_len CHECK (agent_token_hash IS NULL OR octet_length(agent_token_hash) = 32),
                            CONSTRAINT ck_workspaces_stop_reason CHECK (stop_reason IS NULL OR stop_reason IN ('USER', 'IDLE', 'QUOTA', 'MAX_RUNTIME', 'ADMIN', 'ERROR')),
                            CONSTRAINT ck_workspaces_last_error_len CHECK (last_error IS NULL OR char_length(last_error) <= 2000)
);

CREATE INDEX idx_workspaces_state ON workspaces (state);
CREATE INDEX idx_workspaces_running_activity ON workspaces (last_activity_at) WHERE state = 'RUNNING';

CREATE TRIGGER trg_workspaces_updated_at
    BEFORE UPDATE ON workspaces
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE runs (
                      id              uuid        NOT NULL DEFAULT gen_random_uuid(),
                      project_id      uuid        NOT NULL,
                      started_by      uuid        NULL,
                      kind            text        NOT NULL,
                      command         text        NOT NULL,
                      run_config      jsonb       NOT NULL DEFAULT '{}'::jsonb,
                      status          text        NOT NULL,
                      vetoed_by       uuid        NULL,
                      timeout_seconds integer     NOT NULL DEFAULT 1800,
                      settled_at      timestamptz NULL,
                      settled_marker  jsonb       NULL,
                      exit_code       integer     NULL,
                      started_at      timestamptz NULL,
                      finished_at     timestamptz NULL,
                      log_s3_key      text        NULL,
                      log_bytes       bigint      NULL,
                      log_tail        text        NULL,
                      created_at      timestamptz NOT NULL DEFAULT now(),

                      CONSTRAINT pk_runs PRIMARY KEY (id),
                      CONSTRAINT fk_runs_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                      CONSTRAINT fk_runs_started_by FOREIGN KEY (started_by) REFERENCES users (id) ON DELETE SET NULL,
                      CONSTRAINT fk_runs_vetoed_by FOREIGN KEY (vetoed_by) REFERENCES users (id) ON DELETE SET NULL,

                      CONSTRAINT ck_runs_kind CHECK (kind IN ('RUN', 'TEST', 'GIT')),
                      CONSTRAINT ck_runs_command_len CHECK (char_length(command) <= 4000),
                      CONSTRAINT ck_runs_run_config_size CHECK (octet_length(run_config::text) <= 16384),
                      CONSTRAINT ck_runs_status CHECK (status IN ('ANNOUNCED', 'VETOED', 'SETTLING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
                      CONSTRAINT ck_runs_settled_marker_size CHECK (settled_marker IS NULL OR octet_length(settled_marker::text) <= 16384),
                      CONSTRAINT ck_runs_log_s3_key_len CHECK (log_s3_key IS NULL OR char_length(log_s3_key) <= 500),
                      CONSTRAINT ck_runs_log_tail_len CHECK (log_tail IS NULL OR char_length(log_tail) <= 8192)
);

CREATE UNIQUE INDEX uq_runs_one_active_per_project
    ON runs (project_id)
    WHERE status IN ('ANNOUNCED', 'SETTLING', 'RUNNING');
CREATE INDEX idx_runs_project_created ON runs (project_id, created_at DESC);
CREATE INDEX idx_runs_active_status ON runs (status) WHERE status IN ('ANNOUNCED', 'SETTLING', 'RUNNING');

-- Circular FK added after runs exists
ALTER TABLE workspaces
    ADD CONSTRAINT fk_workspaces_active_run
        FOREIGN KEY (active_run_id)
            REFERENCES runs (id)
            ON DELETE SET NULL
            DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE snapshots (
                           id         uuid        NOT NULL DEFAULT gen_random_uuid(),
                           project_id uuid        NOT NULL,
                           kind       text        NOT NULL,
                           label      text        NULL,
                           s3_key     text        NOT NULL,
                           size_bytes bigint      NOT NULL,
                           file_count integer     NOT NULL,
                           created_by uuid        NULL,
                           created_at timestamptz NOT NULL DEFAULT now(),

                           CONSTRAINT pk_snapshots PRIMARY KEY (id),
                           CONSTRAINT uq_snapshots_s3_key UNIQUE (s3_key),
                           CONSTRAINT fk_snapshots_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                           CONSTRAINT fk_snapshots_created_by FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,

                           CONSTRAINT ck_snapshots_kind CHECK (kind IN ('AUTO', 'MANUAL')),
                           CONSTRAINT ck_snapshots_label_len CHECK (label IS NULL OR char_length(label) <= 100),
                           CONSTRAINT ck_snapshots_s3_key_len CHECK (char_length(s3_key) <= 500)
);

CREATE INDEX idx_snapshots_project_created ON snapshots (project_id, created_at DESC);

CREATE TABLE doc_state (
                           project_id uuid        NOT NULL,
                           path       text        NOT NULL,
                           yjs_state  bytea       NOT NULL,
                           version    bigint      NOT NULL DEFAULT 0,
                           updated_at timestamptz NOT NULL DEFAULT now(),

                           CONSTRAINT pk_doc_state PRIMARY KEY (project_id, path),
                           CONSTRAINT fk_doc_state_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,

                           CONSTRAINT ck_doc_state_path_len CHECK (char_length(path) <= 1024),
                           CONSTRAINT ck_doc_state_yjs_size CHECK (octet_length(yjs_state) <= 2097152)
);

CREATE TRIGGER trg_doc_state_updated_at
    BEFORE UPDATE ON doc_state
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
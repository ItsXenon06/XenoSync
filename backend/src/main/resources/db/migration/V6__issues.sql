-- P2: Issues
CREATE TABLE issues (
                        id           uuid        NOT NULL DEFAULT gen_random_uuid(),
                        project_id   uuid        NOT NULL,
                        number       integer     NOT NULL,
                        title        text        NOT NULL,
                        description  text        NOT NULL DEFAULT '',
                        type         text        NOT NULL DEFAULT 'TASK',
                        status       text        NOT NULL DEFAULT 'OPEN',
                        priority     smallint    NOT NULL DEFAULT 2,
                        assignee_id  uuid        NULL,
                        created_by   uuid        NULL,
                        parent_id    uuid        NULL,
                        closed_at    timestamptz NULL,
                        close_reason text        NULL,
                        created_at   timestamptz NOT NULL DEFAULT now(),
                        updated_at   timestamptz NOT NULL DEFAULT now(),
                        deleted_at   timestamptz NULL,

                        CONSTRAINT pk_issues PRIMARY KEY (id),
                        CONSTRAINT uq_issues_project_number UNIQUE (project_id, number),
                        CONSTRAINT uq_issues_project_id UNIQUE (project_id, id),
                        CONSTRAINT fk_issues_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                        CONSTRAINT fk_issues_assignee FOREIGN KEY (assignee_id) REFERENCES users (id) ON DELETE SET NULL,
                        CONSTRAINT fk_issues_created_by FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,
    -- Requires PostgreSQL 15+ for column-list ON DELETE SET NULL
                        CONSTRAINT fk_issues_parent FOREIGN KEY (project_id, parent_id)
                            REFERENCES issues (project_id, id) ON DELETE SET NULL (parent_id),

                        CONSTRAINT ck_issues_title_len CHECK (char_length(title) <= 200),
                        CONSTRAINT ck_issues_description_len CHECK (char_length(description) <= 20000),
                        CONSTRAINT ck_issues_type CHECK (type IN ('TASK', 'BUG', 'FEATURE', 'EPIC', 'CHORE')),
                        CONSTRAINT ck_issues_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'CLOSED')),
                        CONSTRAINT ck_issues_priority CHECK (priority BETWEEN 0 AND 4),
                        CONSTRAINT ck_issues_close_reason_len CHECK (close_reason IS NULL OR char_length(close_reason) <= 500),
                        CONSTRAINT ck_issues_closed_consistency CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)),
                        CONSTRAINT ck_issues_not_self_parent CHECK (parent_id IS DISTINCT FROM id)
    );

CREATE INDEX idx_issues_project_status ON issues (project_id, status);
CREATE INDEX idx_issues_ready_queue ON issues (project_id, priority, number)
    WHERE status <> 'CLOSED' AND deleted_at IS NULL;
CREATE INDEX idx_issues_assignee_open ON issues (assignee_id) WHERE status <> 'CLOSED';
CREATE INDEX idx_issues_project_parent ON issues (project_id, parent_id);

CREATE TRIGGER trg_issues_updated_at
    BEFORE UPDATE ON issues
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE issue_dependencies (
                                    project_id    uuid        NOT NULL,
                                    issue_id      uuid        NOT NULL,
                                    depends_on_id uuid        NOT NULL,
                                    kind          text        NOT NULL,
                                    created_by    uuid        NULL,
                                    created_at    timestamptz NOT NULL DEFAULT now(),

                                    CONSTRAINT pk_issue_dependencies PRIMARY KEY (issue_id, depends_on_id, kind),
                                    CONSTRAINT fk_issue_dependencies_issue FOREIGN KEY (project_id, issue_id)
                                        REFERENCES issues (project_id, id) ON DELETE CASCADE,
                                    CONSTRAINT fk_issue_dependencies_depends_on FOREIGN KEY (project_id, depends_on_id)
                                        REFERENCES issues (project_id, id) ON DELETE CASCADE,
                                    CONSTRAINT fk_issue_dependencies_created_by FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,

                                    CONSTRAINT ck_issue_dependencies_kind CHECK (kind IN ('BLOCKS', 'RELATED', 'DISCOVERED_FROM')),
                                    CONSTRAINT ck_issue_dependencies_not_self CHECK (issue_id <> depends_on_id)
);

CREATE INDEX idx_issue_dependencies_depends_on ON issue_dependencies (depends_on_id);

CREATE TABLE issue_labels (
                              issue_id uuid   NOT NULL,
                              label    citext NOT NULL,

                              CONSTRAINT pk_issue_labels PRIMARY KEY (issue_id, label),
                              CONSTRAINT fk_issue_labels_issue FOREIGN KEY (issue_id) REFERENCES issues (id) ON DELETE CASCADE,
                              CONSTRAINT ck_issue_labels_fmt CHECK (label ~ '^[a-z0-9][a-z0-9 _-]{0,29}$')
    );

CREATE INDEX idx_issue_labels_label_issue ON issue_labels (label, issue_id);

CREATE TABLE issue_comments (
                                id         uuid        NOT NULL DEFAULT gen_random_uuid(),
                                issue_id   uuid        NOT NULL,
                                author_id  uuid        NULL,
                                body       text        NOT NULL,
                                created_at timestamptz NOT NULL DEFAULT now(),
                                edited_at  timestamptz NULL,
                                deleted_at timestamptz NULL,

                                CONSTRAINT pk_issue_comments PRIMARY KEY (id),
                                CONSTRAINT fk_issue_comments_issue FOREIGN KEY (issue_id) REFERENCES issues (id) ON DELETE CASCADE,
                                CONSTRAINT fk_issue_comments_author FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE SET NULL,

                                CONSTRAINT ck_issue_comments_body_len CHECK (char_length(body) <= 10000)
);

CREATE INDEX idx_issue_comments_issue_created ON issue_comments (issue_id, created_at);

CREATE TABLE issue_events (
                              id         bigint      GENERATED ALWAYS AS IDENTITY,
                              issue_id   uuid        NOT NULL,
                              project_id uuid        NOT NULL,
                              actor_id   uuid        NULL,
                              event      text        NOT NULL,
                              data       jsonb       NOT NULL DEFAULT '{}'::jsonb,
                              created_at timestamptz NOT NULL DEFAULT now(),

                              CONSTRAINT pk_issue_events PRIMARY KEY (id),
                              CONSTRAINT fk_issue_events_issue FOREIGN KEY (issue_id) REFERENCES issues (id) ON DELETE CASCADE,
                              CONSTRAINT fk_issue_events_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                              CONSTRAINT fk_issue_events_actor FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE SET NULL,

                              CONSTRAINT ck_issue_events_event CHECK (event IN (
                                                                                'CREATED', 'UPDATED', 'ASSIGNED', 'UNASSIGNED',
                                                                                'STATUS_CHANGED', 'PRIORITY_CHANGED', 'COMMENTED',
                                                                                'DEPENDENCY_ADDED', 'DEPENDENCY_REMOVED',
                                                                                'LABEL_ADDED', 'LABEL_REMOVED', 'REOPENED', 'DELETED'
                                  )),
                              CONSTRAINT ck_issue_events_data_size CHECK (octet_length(data::text) <= 4096)
);

CREATE INDEX idx_issue_events_issue_id ON issue_events (issue_id, id);
CREATE INDEX idx_issue_events_project_id_desc ON issue_events (project_id, id DESC);
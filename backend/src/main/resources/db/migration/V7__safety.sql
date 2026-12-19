CREATE TABLE reports (
                         id                   uuid        NOT NULL DEFAULT gen_random_uuid(),
                         reporter_id          uuid        NULL,
                         target_type          text        NOT NULL,
                         target_id            text        NULL,
                         reason               text        NOT NULL,
                         description          text        NOT NULL,
                         status               text        NOT NULL DEFAULT 'OPEN',
                         handled_by           uuid        NULL,
                         resolution_note      text        NULL,
                         reporter_notified_at timestamptz NULL,
                         created_at           timestamptz NOT NULL DEFAULT now(),
                         resolved_at          timestamptz NULL,

                         CONSTRAINT pk_reports PRIMARY KEY (id),
                         CONSTRAINT fk_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id) ON DELETE SET NULL,
                         CONSTRAINT fk_reports_handled_by FOREIGN KEY (handled_by) REFERENCES users (id) ON DELETE SET NULL,

                         CONSTRAINT ck_reports_target_type CHECK (target_type IN ('PROJECT', 'USER', 'MESSAGE', 'PLATFORM')),
                         CONSTRAINT ck_reports_target_id_len CHECK (target_id IS NULL OR char_length(target_id) <= 64),
                         CONSTRAINT ck_reports_target_consistency CHECK ((target_type = 'PLATFORM') = (target_id IS NULL)),
                         CONSTRAINT ck_reports_reason CHECK (reason IN ('SPAM', 'MALWARE_PHISHING', 'HARASSMENT', 'ILLEGAL', 'BUG', 'OTHER')),
                         CONSTRAINT ck_reports_description_len CHECK (char_length(description) <= 4000),
                         CONSTRAINT ck_reports_status CHECK (status IN ('OPEN', 'REVIEWING', 'ACTIONED', 'DISMISSED')),
                         CONSTRAINT ck_reports_resolution_note_len CHECK (resolution_note IS NULL OR char_length(resolution_note) <= 2000)
);

CREATE UNIQUE INDEX uq_reports_active_anti_spam
    ON reports (reporter_id, target_type, target_id)
    WHERE status IN ('OPEN', 'REVIEWING');
CREATE INDEX idx_reports_status_created ON reports (status, created_at);
CREATE INDEX idx_reports_target ON reports (target_type, target_id);

-- Append-only audit log: grant SELECT, INSERT only to the app's DB role.
CREATE TABLE admin_actions (
                               id          uuid        NOT NULL DEFAULT gen_random_uuid(),
                               admin_id    uuid        NULL,
                               action      text        NOT NULL,
                               target_type text        NOT NULL,
                               target_id   text        NOT NULL,
                               reason      text        NOT NULL,
                               report_id   uuid        NULL,
                               metadata    jsonb       NOT NULL DEFAULT '{}'::jsonb,
                               created_at  timestamptz NOT NULL DEFAULT now(),

                               CONSTRAINT pk_admin_actions PRIMARY KEY (id),
                               CONSTRAINT fk_admin_actions_admin FOREIGN KEY (admin_id) REFERENCES users (id) ON DELETE SET NULL,
                               CONSTRAINT fk_admin_actions_report FOREIGN KEY (report_id) REFERENCES reports (id) ON DELETE SET NULL,

                               CONSTRAINT ck_admin_actions_action CHECK (action IN (
                                   'SUSPEND_USER', 'UNSUSPEND_USER',
                                   'FREEZE_PROJECT', 'UNFREEZE_PROJECT',
                                   'DELETE_PROJECT', 'RESTORE_PROJECT',
                                   'DELETE_MESSAGE', 'DISMISS_REPORT', 'OTHER'
                                   )),
    CONSTRAINT ck_admin_actions_target_type CHECK (target_type IN ('USER', 'PROJECT', 'MESSAGE', 'REPORT')),
    CONSTRAINT ck_admin_actions_target_id_len CHECK (char_length(target_id) <= 64),
    CONSTRAINT ck_admin_actions_reason_len CHECK (char_length(reason) <= 1000),
    CONSTRAINT ck_admin_actions_metadata_size CHECK (octet_length(metadata::text) <= 4096)
);

CREATE INDEX idx_admin_actions_target ON admin_actions (target_type, target_id);
CREATE INDEX idx_admin_actions_admin_created ON admin_actions (admin_id, created_at);

-- Example role privilege enforcement (run with your actual app role name):
-- REVOKE UPDATE, DELETE, TRUNCATE ON admin_actions FROM app_role;
-- GRANT SELECT, INSERT ON admin_actions TO app_role;

-- P2: Notifications
CREATE TABLE notifications (
                               id         uuid        NOT NULL DEFAULT gen_random_uuid(),
                               user_id    uuid        NOT NULL,
                               type       text        NOT NULL,
                               data       jsonb       NOT NULL DEFAULT '{}'::jsonb,
                               created_at timestamptz NOT NULL DEFAULT now(),
                               read_at    timestamptz NULL,

                               CONSTRAINT pk_notifications PRIMARY KEY (id),
                               CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,

                               CONSTRAINT ck_notifications_type CHECK (type IN (
                                                                                'FRIEND_REQUEST', 'FRIEND_ACCEPTED', 'PROJECT_MEMBER_ADDED',
                                                                                'TRANSFER_REQUEST', 'ISSUE_ASSIGNED', 'ISSUE_COMMENT',
                                                                                'MESSAGE', 'REPORT_RESOLVED', 'SYSTEM'
                                   )),
                               CONSTRAINT ck_notifications_data_size CHECK (octet_length(data::text) <= 4096)
);

CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC);
CREATE INDEX idx_notifications_user_unread ON notifications (user_id) WHERE read_at IS NULL;
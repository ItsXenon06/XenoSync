-- ============================================================
-- V9: Schema constraints, composite FKs, and index fixes
-- ============================================================

-- Must fix #1: Disallow '.' and '..' (and leading '.' / '_' / '-') in projects.name
ALTER TABLE projects
DROP CONSTRAINT ck_projects_name_fmt,
    ADD CONSTRAINT ck_projects_name_fmt CHECK (name ~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$');

-- Must fix #2: Replace separate issue_events FKs with one composite FK
ALTER TABLE issue_events
DROP CONSTRAINT fk_issue_events_issue,
    DROP CONSTRAINT fk_issue_events_project,
    ADD CONSTRAINT fk_issue_events_project_issue
        FOREIGN KEY (project_id, issue_id)
        REFERENCES issues (project_id, id)
        ON DELETE CASCADE;

-- Must fix #4: Enforce resolved_at consistency on reports
ALTER TABLE reports
    ADD CONSTRAINT ck_reports_resolved_consistency
        CHECK ((status IN ('ACTIONED', 'DISMISSED')) = (resolved_at IS NOT NULL));

-- Must fix #5: Ensure usage_records.period is always the first day of the month
ALTER TABLE usage_records
    ADD CONSTRAINT ck_usage_records_period_month_start
        CHECK (period = date_trunc('month', period)::date);

-- Must fix #6: Ensure plan_limits values are positive (max_secrets_per_project may be 0)
ALTER TABLE plan_limits
    ADD CONSTRAINT ck_plan_limits_positive CHECK (
        max_projects > 0
            AND max_concurrent_workspaces > 0
            AND monthly_workspace_seconds > 0
            AND max_storage_bytes > 0
            AND max_project_bytes > 0
            AND max_file_bytes > 0
            AND max_file_count > 0
            AND max_secrets_per_project >= 0
            AND max_run_seconds > 0
            AND workspace_cpu_millis > 0
            AND workspace_memory_mb > 0
        );

-- Must fix #7: Enforce email length limit on email_tokens
ALTER TABLE email_tokens
    ADD CONSTRAINT ck_email_tokens_email_len
        CHECK (char_length(email::text) <= 254);

-- Should fix #1: project_transfers self-transfer check, resolved_at consistency, and pending index
ALTER TABLE project_transfers
    ADD CONSTRAINT ck_project_transfers_not_self
        CHECK (from_user_id <> to_user_id),
    ADD CONSTRAINT ck_project_transfers_resolved_consistency
        CHECK ((status = 'PENDING') = (resolved_at IS NULL));

CREATE INDEX idx_project_transfers_to_user_pending
    ON project_transfers (to_user_id)
    WHERE status = 'PENDING';

-- Should fix #2: Prevent messages.reply_to_id from crossing conversations (PostgreSQL 15+)
ALTER TABLE messages
    ADD CONSTRAINT uq_messages_conversation_id UNIQUE (conversation_id, id),
DROP CONSTRAINT fk_messages_reply_to,
    ADD CONSTRAINT fk_messages_reply_to
        FOREIGN KEY (conversation_id, reply_to_id)
        REFERENCES messages (conversation_id, id)
        ON DELETE SET NULL (reply_to_id);

-- Should fix #3: Index conversations.user_high_id for DM lookups
CREATE INDEX idx_conversations_user_high_id
    ON conversations (user_high_id)
    WHERE user_high_id IS NOT NULL;

-- Should fix #4: Ensure runs.timeout_seconds is positive
ALTER TABLE runs
    ADD CONSTRAINT ck_runs_timeout_positive
        CHECK (timeout_seconds > 0);

-- Should fix #5: Disallow blank issue titles
ALTER TABLE issues
    ADD CONSTRAINT ck_issues_title_not_blank
        CHECK (char_length(btrim(title)) >= 1);

-- Should fix #6: Disallow empty non-deleted issue comments
ALTER TABLE issue_comments
    ADD CONSTRAINT ck_issue_comments_body_not_empty
        CHECK (deleted_at IS NOT NULL OR char_length(body) >= 1);

-- Should fix #7: Disallow blank user display names
ALTER TABLE users
    ADD CONSTRAINT ck_users_display_name_not_blank
        CHECK (char_length(btrim(display_name)) >= 1);

-- Nice to have #1: Drop redundant index covered by uq_auth_identities_user_provider (user_id, provider)
DROP INDEX IF EXISTS idx_auth_identities_user_id;
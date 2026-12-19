-- P2: Messaging
CREATE TABLE conversations (
                               id              uuid        NOT NULL DEFAULT gen_random_uuid(),
                               type            text        NOT NULL,
                               project_id      uuid        NULL,
                               user_low_id     uuid        NULL,
                               user_high_id    uuid        NULL,
                               last_message_at timestamptz NULL,
                               created_at      timestamptz NOT NULL DEFAULT now(),

                               CONSTRAINT pk_conversations PRIMARY KEY (id),
                               CONSTRAINT uq_conversations_dm_pair UNIQUE (user_low_id, user_high_id),
                               CONSTRAINT fk_conversations_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
                               CONSTRAINT fk_conversations_user_low FOREIGN KEY (user_low_id) REFERENCES users (id) ON DELETE SET NULL,
                               CONSTRAINT fk_conversations_user_high FOREIGN KEY (user_high_id) REFERENCES users (id) ON DELETE SET NULL,

                               CONSTRAINT ck_conversations_type CHECK (type IN ('DIRECT', 'PROJECT')),
                               CONSTRAINT ck_conversations_shape CHECK (
                                   (type = 'PROJECT' AND project_id IS NOT NULL AND user_low_id IS NULL AND user_high_id IS NULL)
                                       OR (type = 'DIRECT' AND project_id IS NULL AND (user_low_id IS NULL OR user_high_id IS NULL OR user_low_id < user_high_id))
                                   )
);

CREATE UNIQUE INDEX uq_conversations_project ON conversations (project_id) WHERE type = 'PROJECT';

CREATE TABLE conversation_members (
                                      conversation_id      uuid        NOT NULL,
                                      user_id              uuid        NOT NULL,
                                      last_read_message_id bigint      NULL,
                                      muted                boolean     NOT NULL DEFAULT false,
                                      joined_at            timestamptz NOT NULL DEFAULT now(),

                                      CONSTRAINT pk_conversation_members PRIMARY KEY (conversation_id, user_id),
                                      CONSTRAINT fk_conversation_members_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
                                      CONSTRAINT fk_conversation_members_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_conversation_members_user_id ON conversation_members (user_id);

CREATE TABLE messages (
                          id              bigint      GENERATED ALWAYS AS IDENTITY,
                          conversation_id uuid        NOT NULL,
                          sender_id       uuid        NULL,
                          body            text        NOT NULL,
                          reply_to_id     bigint      NULL,
                          created_at      timestamptz NOT NULL DEFAULT now(),
                          edited_at       timestamptz NULL,
                          deleted_at      timestamptz NULL,

                          CONSTRAINT pk_messages PRIMARY KEY (id),
                          CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
                          CONSTRAINT fk_messages_sender FOREIGN KEY (sender_id) REFERENCES users (id) ON DELETE SET NULL,
                          CONSTRAINT fk_messages_reply_to FOREIGN KEY (reply_to_id) REFERENCES messages (id) ON DELETE SET NULL,

                          CONSTRAINT ck_messages_body_len CHECK (deleted_at IS NOT NULL OR char_length(body) BETWEEN 1 AND 4000)
);

CREATE INDEX idx_messages_conversation_id_desc ON messages (conversation_id, id DESC);
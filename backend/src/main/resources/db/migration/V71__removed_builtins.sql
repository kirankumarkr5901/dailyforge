-- Built-in mobility flows and skills a user removed (owner request: every flow and skill
-- can be removed, for good). The built-ins live in code, so removing one records it here
-- and the boards leave it out. There's no way back in the app.
CREATE TABLE removed_builtin (
    user_id     UUID                     NOT NULL,
    kind        VARCHAR(10)              NOT NULL,
    code        VARCHAR(40)              NOT NULL,
    removed_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_removed_builtin PRIMARY KEY (user_id, kind, code),
    CONSTRAINT fk_removed_builtin_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_removed_builtin_kind CHECK (kind IN ('MOBILITY', 'SKILL'))
);

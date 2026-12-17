-- Run once while connected to task_calendar.
BEGIN;

CREATE TABLE users (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email varchar(254) NOT NULL,
    password_hash text NOT NULL,
    CONSTRAINT users_email_format
        CHECK (email ~ '^[^[:space:]@]+@[^[:space:]@]+[.][^[:space:]@]+$'),
    CONSTRAINT users_password_hash_not_blank
        CHECK (password_hash ~ '[^[:space:]]')
);

CREATE UNIQUE INDEX users_email_unique ON users (lower(email));

CREATE TABLE categories (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name varchar(50) NOT NULL UNIQUE,
    color varchar(7) NOT NULL,
    CONSTRAINT categories_name_not_blank CHECK (name ~ '[^[:space:]]'),
    CONSTRAINT categories_color_format CHECK (color ~ '^#[0-9A-Fa-f]{6}$')
);

CREATE TABLE tasks (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id bigint REFERENCES categories (id) ON DELETE SET NULL,
    title varchar(200) NOT NULL,
    description varchar(2000),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'planned',
    CONSTRAINT tasks_title_not_blank CHECK (title ~ '[^[:space:]]'),
    CONSTRAINT tasks_valid_interval CHECK (
        isfinite(starts_at) AND isfinite(ends_at) AND ends_at > starts_at
    ),
    CONSTRAINT tasks_valid_status CHECK (status IN ('planned', 'completed'))
);

CREATE INDEX tasks_user_starts_at_idx ON tasks (user_id, starts_at);

CREATE TABLE reminders (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id bigint NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    minutes_before_start integer NOT NULL,
    read_at timestamptz,
    CONSTRAINT reminders_nonnegative_offset CHECK (minutes_before_start >= 0),
    CONSTRAINT reminders_read_at_finite CHECK (isfinite(read_at)),
    CONSTRAINT reminders_unique_offset UNIQUE (task_id, minutes_before_start)
);

CREATE TABLE task_history (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id bigint NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    changed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    event_type varchar(20) NOT NULL,
    old_values jsonb NOT NULL,
    new_values jsonb NOT NULL,
    CONSTRAINT task_history_changed_at_finite CHECK (isfinite(changed_at)),
    CONSTRAINT task_history_valid_event_type
        CHECK (event_type IN ('rescheduled', 'status_changed')),
    CONSTRAINT task_history_old_values_object CHECK (jsonb_typeof(old_values) = 'object'),
    CONSTRAINT task_history_new_values_object CHECK (jsonb_typeof(new_values) = 'object')
);

CREATE INDEX task_history_task_changed_at_idx
    ON task_history (task_id, changed_at DESC, id DESC);

INSERT INTO categories (name, color) VALUES
    ('Учёба', '#2563EB'),
    ('Личное', '#16A34A'),
    ('Работа', '#9333EA');

COMMIT;

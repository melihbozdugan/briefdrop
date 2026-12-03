CREATE TABLE plans (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    max_projects INT NOT NULL DEFAULT 1,
    max_storage_mb BIGINT NOT NULL DEFAULT 100,
    price_usd NUMERIC(10,2) NOT NULL DEFAULT 0,
    price_try NUMERIC(10,2) NOT NULL DEFAULT 0,
    has_reminders BOOLEAN NOT NULL DEFAULT FALSE,
    has_white_label BOOLEAN NOT NULL DEFAULT FALSE,
    has_custom_domain BOOLEAN NOT NULL DEFAULT FALSE,
    is_lifetime BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE subscriptions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    plan_id BIGINT NOT NULL REFERENCES plans(id),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    stripe_session_id VARCHAR(100),
    expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE reminders (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    interval_hours INT NOT NULL DEFAULT 24,
    last_sent_at TIMESTAMP WITH TIME ZONE,
    next_send_at TIMESTAMP WITH TIME ZONE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_subscriptions_user ON subscriptions(user_id);
CREATE INDEX idx_reminders_project ON reminders(project_id);
CREATE INDEX idx_reminders_next ON reminders(next_send_at) WHERE active = TRUE;

INSERT INTO plans (name, max_projects, max_storage_mb, price_usd, price_try, has_reminders, has_white_label, has_custom_domain, is_lifetime) VALUES
    ('FREE', 1, 100, 0, 0, FALSE, FALSE, FALSE, FALSE),
    ('PRO', 10, 10240, 9.00, 149.00, TRUE, TRUE, FALSE, FALSE),
    ('LIFETIME', 999, 51200, 49.00, 899.00, TRUE, TRUE, TRUE, TRUE);

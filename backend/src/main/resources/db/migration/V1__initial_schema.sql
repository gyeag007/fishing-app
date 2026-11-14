CREATE TABLE installations (
    id UUID PRIMARY KEY,
    credential_hash CHAR(64) NOT NULL UNIQUE,
    push_token_ciphertext TEXT,
    push_token_nonce TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE alert_rules (
    id UUID PRIMARY KEY,
    installation_id UUID NOT NULL REFERENCES installations(id) ON DELETE CASCADE,
    station_id TEXT NOT NULL,
    station_name TEXT NOT NULL,
    state_code CHAR(2) NOT NULL CHECK (state_code IN ('08', '56')),
    series_id TEXT NOT NULL,
    parameter_code CHAR(5) NOT NULL,
    direction TEXT NOT NULL CHECK (direction IN ('ABOVE', 'BELOW')),
    threshold_canonical NUMERIC NOT NULL,
    enabled BOOLEAN NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    evaluation_rule_revision BIGINT,
    last_observation_id TEXT,
    last_observation_at TIMESTAMPTZ,
    last_fresh_at TIMESTAMPTZ,
    is_beyond_threshold BOOLEAN,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX alert_rules_enabled_series_idx
    ON alert_rules (series_id)
    WHERE enabled = TRUE;

CREATE INDEX alert_rules_installation_idx
    ON alert_rules (installation_id, updated_at DESC);

CREATE TABLE alert_events (
    event_id TEXT PRIMARY KEY,
    installation_id UUID NOT NULL REFERENCES installations(id) ON DELETE CASCADE,
    rule_id UUID NOT NULL REFERENCES alert_rules(id) ON DELETE CASCADE,
    station_id TEXT NOT NULL,
    observation_id TEXT NOT NULL,
    measurement_code CHAR(5) NOT NULL,
    value_canonical NUMERIC NOT NULL,
    threshold_canonical NUMERIC NOT NULL,
    direction TEXT NOT NULL CHECK (direction IN ('ABOVE', 'BELOW')),
    observed_at TIMESTAMPTZ NOT NULL,
    delivery_status TEXT NOT NULL CHECK (delivery_status IN ('PENDING', 'SENT', 'NO_TOKEN', 'NO_SENDER', 'INVALID_TOKEN', 'RETRY', 'FAILED')),
    created_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ
);

CREATE INDEX alert_events_pending_idx
    ON alert_events (created_at)
    WHERE delivery_status IN ('PENDING', 'RETRY');

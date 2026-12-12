CREATE TABLE IF NOT EXISTS participants (
    user_id UUID PRIMARY KEY,
    code_hash BYTEA NOT NULL UNIQUE CHECK (octet_length(code_hash) = 32)
);

CREATE TABLE IF NOT EXISTS gps_check_ins (
    user_id UUID NOT NULL REFERENCES participants (user_id),
    check_in_id UUID NOT NULL,
    recorded_at_ms BIGINT NOT NULL CHECK (recorded_at_ms > 0),
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, check_in_id)
);

CREATE INDEX IF NOT EXISTS gps_check_ins_user_recorded_at
    ON gps_check_ins (user_id, recorded_at_ms);

CREATE TABLE IF NOT EXISTS carbon_members (
    member_id BIGSERIAL PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE REFERENCES participants(user_id)
);
-- Legacy carbon_trips tables in existing databases are intentionally preserved but unused.

CREATE TABLE IF NOT EXISTS study_request_limits (
    user_id UUID PRIMARY KEY REFERENCES participants, slot TIMESTAMPTZ NOT NULL, used INT NOT NULL
);
CREATE TABLE IF NOT EXISTS carbon_claims (
    ticket_id UUID PRIMARY KEY, member_id BIGINT NOT NULL REFERENCES carbon_members,
    model_version TEXT NOT NULL DEFAULT 'cag-fy2324-solo-v2', scenario_grams INT NOT NULL CHECK (scenario_grams >= 0), legs JSONB NOT NULL,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS carbon_verified (
    ticket_id UUID PRIMARY KEY REFERENCES carbon_claims, member_id BIGINT NOT NULL REFERENCES carbon_members,
    grams INT NOT NULL CHECK (grams > 0), evidence_ref TEXT NOT NULL UNIQUE,
    reviewed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

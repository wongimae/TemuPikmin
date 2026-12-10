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

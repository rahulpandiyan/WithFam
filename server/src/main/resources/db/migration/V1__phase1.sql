-- Phase 1 (R0 foundation): identity, circles, grants, status-only events.
-- Production runs PostgreSQL/PostGIS on RDS (see infra/). Timestamps are UTC.
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE users (
    id UUID PRIMARY KEY,
    display_name TEXT NOT NULL,
    email TEXT NOT NULL UNIQUE
);

CREATE TABLE devices (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    label TEXT NOT NULL
);

CREATE TABLE sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    device_id UUID NOT NULL REFERENCES devices(id),
    token_digest TEXT NOT NULL UNIQUE,
    created_at TIMESTAMP NOT NULL,
    revoked_at TIMESTAMP NULL
);

CREATE TABLE circles (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users(id),
    name TEXT NOT NULL
);

CREATE TABLE memberships (
    circle_id UUID NOT NULL REFERENCES circles(id),
    user_id UUID NOT NULL REFERENCES users(id),
    PRIMARY KEY (circle_id, user_id)
);

CREATE TABLE invites (
    id UUID PRIMARY KEY,
    circle_id UUID NOT NULL REFERENCES circles(id),
    token_digest TEXT NOT NULL UNIQUE,
    created_by UUID NOT NULL REFERENCES users(id),
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP NULL
);

CREATE TABLE grants (
    id UUID PRIMARY KEY,
    circle_id UUID NOT NULL REFERENCES circles(id),
    owner_id UUID NOT NULL REFERENCES users(id),
    viewer_id UUID NOT NULL REFERENCES users(id),
    scope TEXT NOT NULL CHECK (scope IN ('STATUS_ONLY','APPROXIMATE','EXACT')),
    valid_from TIMESTAMP NOT NULL,
    valid_until TIMESTAMP NULL,
    revoked_at TIMESTAMP NULL,
    version INT NOT NULL DEFAULT 1
);
CREATE INDEX grants_viewer_idx ON grants(viewer_id) WHERE revoked_at IS NULL;

-- Status-only events carry NO coordinates by design in Phase 1: status-only
-- payloads, queues, backups and logs must never contain raw fixes (PRD FR-06/07).
CREATE TABLE status_events (
    id UUID PRIMARY KEY,
    client_event_id UUID NOT NULL,
    device_id UUID NOT NULL REFERENCES devices(id),
    subject_id UUID NOT NULL REFERENCES users(id),
    kind TEXT NOT NULL CHECK (kind IN ('OK')),
    place_label TEXT NULL,
    observed_at TIMESTAMP NOT NULL,
    received_at TIMESTAMP NOT NULL,
    UNIQUE (device_id, client_event_id)
);

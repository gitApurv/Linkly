CREATE TYPE link_status AS ENUM ('ACTIVE', 'EXPIRED', 'REVOKED', 'SUSPENDED');

CREATE TABLE links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    short_code VARCHAR(32) NOT NULL,
    original_url TEXT NOT NULL,
    url_hash VARCHAR(64) NOT NULL,
    is_custom BOOLEAN NOT NULL DEFAULT FALSE,
    status link_status NOT NULL DEFAULT 'ACTIVE',
    click_count BIGINT NOT NULL DEFAULT 0,
    max_clicks BIGINT,
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_links_short_code UNIQUE (short_code)
);

CREATE INDEX idx_links_short_code ON links (short_code);
CREATE INDEX idx_links_status_expires ON links (status, expires_at) WHERE status = 'ACTIVE';
CREATE INDEX idx_links_url_hash ON links (url_hash);

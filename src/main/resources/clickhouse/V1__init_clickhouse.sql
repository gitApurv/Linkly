CREATE DATABASE IF NOT EXISTS linkly_analytics;

CREATE TABLE IF NOT EXISTS linkly_analytics.clicks (
    click_id UUID,
    link_id UUID,
    short_code LowCardinality(String),
    event_time DateTime64(3, 'UTC'),
    ip_hash FixedString(64),
    country LowCardinality(String),
    city String,
    device_type LowCardinality(String),
    browser LowCardinality(String),
    os LowCardinality(String),
    referer String,
    utm_source LowCardinality(String),
    utm_medium LowCardinality(String),
    utm_campaign LowCardinality(String)
) ENGINE = MergeTree()
PARTITION BY toYYYYMM(event_time)
ORDER BY (link_id, event_time, short_code);

package com.linkly.analytics;

import com.linkly.dto.LinkClickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

@Component
public class ClickHouseBatchConsumer {

    private static final Logger log = LoggerFactory.getLogger(ClickHouseBatchConsumer.class);
    private static final int BATCH_SIZE_THRESHOLD = 5000;
    private static final long TIME_THRESHOLD_MS = 2000; // 2 seconds

    private static final String INSERT_SQL = """
            INSERT INTO linkly_analytics.clicks (
                click_id, link_id, short_code, event_time, ip_hash,
                country, city, device_type, browser, os,
                referer, utm_source, utm_medium, utm_campaign
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final String clickhouseUrl;
    private final String clickhouseUser;
    private final String clickhousePassword;

    private final ConcurrentLinkedQueue<LinkClickEvent> buffer = new ConcurrentLinkedQueue<>();
    private volatile long lastFlushTime = System.currentTimeMillis();

    public ClickHouseBatchConsumer(@Value("${clickhouse.url:jdbc:ch://localhost:8123/linkly_analytics}") String clickhouseUrl,
                                   @Value("${clickhouse.user:default}") String clickhouseUser,
                                   @Value("${clickhouse.password:}") String clickhousePassword) {
        this.clickhouseUrl = clickhouseUrl;
        this.clickhouseUser = clickhouseUser;
        this.clickhousePassword = clickhousePassword;
    }

    @KafkaListener(topics = "linkly.clicks.raw", groupId = "linkly-clickhouse-consumer")
    public void consume(LinkClickEvent event) {
        try {
            buffer.add(event);

            // Volume Trigger: Check if queue reached 5,000 events
            if (buffer.size() >= BATCH_SIZE_THRESHOLD) {
                flushBuffer();
            }
        } catch (Exception e) {
            log.error("Failed to process click event from Kafka: {}", event, e);
        }
    }

    /**
     * Time Trigger: Checks every 500ms if 2 seconds have elapsed since last flush.
     */
    @Scheduled(fixedDelay = 500)
    public void scheduledTimeTrigger() {
        if (!buffer.isEmpty() && (System.currentTimeMillis() - lastFlushTime >= TIME_THRESHOLD_MS)) {
            flushBuffer();
        }
    }

    private synchronized void flushBuffer() {
        if (buffer.isEmpty()) {
            return;
        }

        List<LinkClickEvent> eventsToFlush = new ArrayList<>();
        LinkClickEvent event;
        while ((event = buffer.poll()) != null && eventsToFlush.size() < BATCH_SIZE_THRESHOLD) {
            eventsToFlush.add(event);
        }

        if (eventsToFlush.isEmpty()) {
            return;
        }

        try (Connection conn = DriverManager.getConnection(clickhouseUrl, clickhouseUser, clickhousePassword);
             PreparedStatement ps = conn.prepareStatement(INSERT_SQL)) {

            for (LinkClickEvent e : eventsToFlush) {
                ps.setObject(1, e.clickId());
                ps.setObject(2, e.linkId());
                ps.setString(3, e.shortCode());
                ps.setTimestamp(4, Timestamp.from(e.timestamp()));
                ps.setString(5, e.ipHash());
                ps.setString(6, e.country() != null ? e.country() : "UNKNOWN");
                ps.setString(7, e.city() != null ? e.city() : "UNKNOWN");
                ps.setString(8, e.deviceType() != null ? e.deviceType() : "UNKNOWN");
                ps.setString(9, e.browser() != null ? e.browser() : "UNKNOWN");
                ps.setString(10, e.os() != null ? e.os() : "UNKNOWN");
                ps.setString(11, e.referer() != null ? e.referer() : "Direct");
                ps.setString(12, e.utmSource() != null ? e.utmSource() : "");
                ps.setString(13, e.utmMedium() != null ? e.utmMedium() : "");
                ps.setString(14, e.utmCampaign() != null ? e.utmCampaign() : "");
                ps.addBatch();
            }

            ps.executeBatch();
            lastFlushTime = System.currentTimeMillis();
            log.debug("Flushed {} click events to ClickHouse MergeTree", eventsToFlush.size());

        } catch (Exception e) {
            log.error("Failed to batch insert {} click events into ClickHouse", eventsToFlush.size(), e);
            // Re-queue events on failure so they are not lost
            buffer.addAll(eventsToFlush);
        }
    }
}

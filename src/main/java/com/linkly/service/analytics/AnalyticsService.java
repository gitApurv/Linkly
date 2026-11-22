package com.linkly.service.analytics;

import com.linkly.dto.AnalyticsResponseDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsService.class);

    private final String clickhouseUrl;
    private final String clickhouseUser;
    private final String clickhousePassword;

    public AnalyticsService(@Value("${clickhouse.url:jdbc:ch://localhost:8123/linkly_analytics}") String clickhouseUrl,
                            @Value("${clickhouse.user:default}") String clickhouseUser,
                            @Value("${clickhouse.password:}") String clickhousePassword) {
        this.clickhouseUrl = clickhouseUrl;
        this.clickhouseUser = clickhouseUser;
        this.clickhousePassword = clickhousePassword;
    }

    public AnalyticsResponseDto getAnalytics(String shortCode, Instant from, Instant to) {
        long totalClicks = 0;
        long uniqueVisitors = 0;
        Map<String, Long> countries = new LinkedHashMap<>();
        Map<String, Long> devices = new LinkedHashMap<>();
        Map<String, Long> topReferrers = new LinkedHashMap<>();

        try (Connection conn = DriverManager.getConnection(clickhouseUrl, clickhouseUser, clickhousePassword)) {

            // 1. Total Clicks & Unique Visitors
            String summarySql = """
                    SELECT count() AS total, uniqExact(ip_hash) AS uniques
                    FROM linkly_analytics.clicks
                    WHERE short_code = ? AND event_time >= ? AND event_time <= ?
                    """;
            try (PreparedStatement ps = conn.prepareStatement(summarySql)) {
                ps.setString(1, shortCode);
                ps.setTimestamp(2, Timestamp.from(from));
                ps.setTimestamp(3, Timestamp.from(to));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalClicks = rs.getLong("total");
                        uniqueVisitors = rs.getLong("uniques");
                    }
                }
            }

            // 2. Country Breakdown
            String countrySql = """
                    SELECT country, count() AS cnt
                    FROM linkly_analytics.clicks
                    WHERE short_code = ? AND event_time >= ? AND event_time <= ?
                    GROUP BY country ORDER BY cnt DESC LIMIT 20
                    """;
            try (PreparedStatement ps = conn.prepareStatement(countrySql)) {
                ps.setString(1, shortCode);
                ps.setTimestamp(2, Timestamp.from(from));
                ps.setTimestamp(3, Timestamp.from(to));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        countries.put(rs.getString("country"), rs.getLong("cnt"));
                    }
                }
            }

            // 3. Device Breakdown
            String deviceSql = """
                    SELECT device_type, count() AS cnt
                    FROM linkly_analytics.clicks
                    WHERE short_code = ? AND event_time >= ? AND event_time <= ?
                    GROUP BY device_type ORDER BY cnt DESC
                    """;
            try (PreparedStatement ps = conn.prepareStatement(deviceSql)) {
                ps.setString(1, shortCode);
                ps.setTimestamp(2, Timestamp.from(from));
                ps.setTimestamp(3, Timestamp.from(to));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        devices.put(rs.getString("device_type"), rs.getLong("cnt"));
                    }
                }
            }

            // 4. Top Referrers
            String refererSql = """
                    SELECT referer, count() AS cnt
                    FROM linkly_analytics.clicks
                    WHERE short_code = ? AND event_time >= ? AND event_time <= ?
                    GROUP BY referer ORDER BY cnt DESC LIMIT 10
                    """;
            try (PreparedStatement ps = conn.prepareStatement(refererSql)) {
                ps.setString(1, shortCode);
                ps.setTimestamp(2, Timestamp.from(from));
                ps.setTimestamp(3, Timestamp.from(to));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        topReferrers.put(rs.getString("referer"), rs.getLong("cnt"));
                    }
                }
            }

        } catch (Exception e) {
            log.error("Failed to query ClickHouse analytics for slug: {}", shortCode, e);
        }

        return new AnalyticsResponseDto(shortCode, totalClicks, uniqueVisitors, countries, devices, topReferrers);
    }
}

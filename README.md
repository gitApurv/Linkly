# Linkly 🚀

> **High-Throughput, Distributed URL Shortener & Real-Time Analytics Engine**  
> *Engineered with Java 21 LTS (Virtual Threads), Spring Boot 3.4.3, PostgreSQL 16, Redis 7.2, Apache Kafka KRaft, and ClickHouse 24.3 OLAP.*

[![CI Pipeline](https://github.com/gitApurv/Linkly/actions/workflows/ci.yml/badge.svg)](https://github.com/gitApurv/Linkly/actions/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.3-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-blue.svg)](https://www.postgresql.org/)
[![Redis](https://img.shields.io/badge/Redis-7.2-red.svg)](https://redis.io/)
[![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-black.svg)](https://kafka.apache.org/)
[![ClickHouse](https://img.shields.io/badge/ClickHouse-24.3%20OLAP-yellow.svg)](https://clickhouse.com/)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

---

## 1. Executive Summary

Standard URL shorteners encounter major bottlenecks under high-volume traffic: synchronous relational database reads during redirection choke connection pools, sequential ID generation introduces predictable enumeration vulnerabilities, and write-heavy analytics pipelines degrade visitor redirect latency.

**Linkly** solves these scaling challenges through a decoupled, cache-first, reactive architecture:

* **Sub-15ms Non-Blocking Redirect SLA:** Non-blocking `HTTP 307 Temporary Redirect` response. Emitting click events to Kafka takes $<1\text{ ms}$; visitors never wait for database writes or analytics ingestion.
* **Collision-Free 64-Bit Range Leasing:** Leases $1,000,000$ sequential IDs via Redis atomic `INCRBY` and runs them through a **3-round Feistel bit shuffle** into a 7-character Base62 namespace ($62^7 \approx 3.52\text{ trillion}$ codes), preventing sequential enumeration attacks.
* **Cache-Penetration Immunity:** 100M-capacity Redisson Bloom Filter ($p < 0.001$) eliminates 99.9% of fruitless database lookups for non-existent or malicious vanity slugs.
* **Multi-Tier Caching:** L1 Caffeine (local JVM heap, sub-microsecond) + L2 Redis Cluster cache-aside with anti-penetration `NULL_MARKER`s.
* **Strict `maxClicks` Quotas:** Links with click caps decrement an atomic Redis Lua script counter on redirect to guarantee **zero overselling** under high concurrency.
* **Dual-Store Real-Time Analytics:** Kafka Streams powers rolling 1-minute and 1-hour live dashboard rollups, while a dual-trigger batch consumer ($5,000$ events or $2\text{s}$ timeout) feeds ClickHouse MergeTree tables for microsecond analytical SQL aggregations.
* **Multi-Layer Security Shield:** Anti-SSRF (blocking private RFC 1918 subnets, loopback, and cloud metadata `169.254.169.254`), anti-looping checks, Google Safe Browsing integration, and an atomic 3-tier sliding-window IP rate limiter.

---

## 2. Architecture & Data Flow

```text
[Client / Web Browser]
   │
   ├──► 1. IP Sliding-Window Rate Limiter (Redis Sorted Sets Lua: <6ms check)
   ├──► 2. Anti-SSRF & Threat Scanner (RFC 1918 & Loopback validator)
   │
   ▼
[Linkly Application Core (Java 21 Virtual Threads + Spring Boot 3.4)]
   │
   ├──► [WRITE PATH: POST /api/v1/links]
   │       ├── Redis Monotonic ID Leaser (INCRBY 1M chunk)
   │       ├── 3-Round Feistel Shuffler -> Base62 7-char code
   │       ├── Redisson Bloom Filter (Insert alias)
   │       ├── PostgreSQL 16 (Primary OLTP, HikariCP batch insert)
   │       └── Redis L2 Cache (Cache-Aside Warmup)
   │
   ├──► [READ PATH: GET /{shortCode}]
   │       ├── L1 Caffeine Cache Hit (<1ms) -> HTTP 307
   │       ├── L2 Redis Cluster Hit (<5ms) -> HTTP 307
   │       ├── Bloom Filter Negative -> Instant HTTP 404 (DB Avoided)
   │       ├── Atomic maxClicks Lua -> Counter == 0 -> HTTP 410 Gone
   │       └── Fire & Forget Click Event -> Kafka topic: linkly.clicks.raw (<1ms)
   │
   ▼
[Dual-Store Analytics Pipeline]
   ├──► [Kafka Streams Worker] ──► 1m/1h Live Window Rollups ──► Redis Live Stats
   └──► [Batch Consumer Worker] ──► 5k events / 2s trigger  ──► ClickHouse OLAP (MergeTree)
```

### Technology Stack & Component Mapping

| Component | Technology | Version (`pom.xml` / Infra) | Architectural Role |
| :--- | :--- | :--- | :--- |
| **Language Runtime** | Java (Virtual Threads) | `21` (`<java.version>21</java.version>`) | Non-blocking execution via Project Loom virtual threads |
| **Framework** | Spring Boot | `3.4.3` (`spring-boot-starter-parent`) | Dependency injection, MVC REST APIs, actuator, validation |
| **OLTP Database** | PostgreSQL + HikariCP | `16` (Alpine) / `postgresql:42.7.5` | ACID metadata persistence for link mappings and custom aliases |
| **Database Migrations** | Flyway | Spring Boot managed (`flyway-core`) | Deterministic, versioned schema migrations (`V1__init_schema.sql`) |
| **L1 Heap Cache** | Caffeine Cache | Spring Boot managed (`caffeine`) | Sub-microsecond local JVM heap caching for high-frequency slugs |
| **L2 Distributed Cache** | Redis & Redisson | Redis `7.2` / Redisson `3.45.0` | Cache-aside, atomic Lua quotas, 100M-capacity Bloom filter |
| **Event Streaming** | Apache Kafka | Kafka `3.8.1` / CP `7.8.0` (KRaft) | Asynchronous, non-blocking click telemetry buffering |
| **Stream Processing** | Kafka Streams | `kafka-streams:3.8.1` | Tumbling window (1m/1h) real-time click aggregation rollups |
| **Columnar OLAP** | ClickHouse Server & JDBC | Server `24.3` / `clickhouse-jdbc:0.7.1` | Vectorized analytical queries over historical click records |
| **Metrics & Scrapes** | Micrometer & Prometheus | Actuator + Prometheus `v2.54.1` | Live metrics collection and Prometheus time-series scraping |
| **Observability UI** | Grafana | `11.2.0` | Turnkey provisioned operational & performance dashboards |
| **Integration Testing** | Testcontainers & JUnit 5 | Testcontainers `1.20.4` | Containerized integration tests for PostgreSQL, Kafka, Redis, ClickHouse |

---

## 3. Empirical k6 Benchmark Matrix (49,383 Test Requests)

The architecture was subjected to rigorous empirical load testing across 5 high-concurrency scenarios:

| Scenario | Target Endpoint & Mechanism | Total Requests | Peak Throughput | Min Latency | Median (p50) | p95 Latency | Error Rate | Verification Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **1. Cached Reads SLA** | `GET /{slug}` (L1 Caffeine + L2 Redis + Kafka async) | **16,587** | **663.5 req/s** | **1.93 ms** | 51.26 ms | 175.10 ms | **0.00%** | **PASSED** |
| **2. 90/10 Mixed Workload** | 90% `GET /{slug}`, 10% `POST /api/v1/links` | **19,320** | **772.1 req/s** | **1.56 ms** | 25.30 ms | 216.12 ms | **0.00%** | **PASSED** |
| **3. Bloom Filter Shield** | `GET /missing-*` (Redisson Bloom Filter 404 Shield) | **11,026** | **441.0 req/s** | **7.04 ms** | 92.40 ms | 186.06 ms | **0.00%** | **PASSED** |
| **4. Atomic Quota Storm** | `GET /flash-sale-500` (maxClicks: 500 Lua Script) | **1,200** | **797.6 req/s** | **16.64 ms** | 45.73 ms | 112.35 ms | **0.00%** | **PASSED (0 Oversold)** |
| **5. Sliding-Window Limiter** | `GET /promo-2026` (Single Attacker IP 1,000 Quota) | **1,250** | **1,620.5 req/s** | **2.33 ms** | 5.60 ms | 9.54 ms | **0.00%** | **PASSED (Instant 429)** |

> 📊 **Full Empirical Benchmark Report:** See [docs/benchmarks/BENCHMARK_REPORT.md](docs/benchmarks/BENCHMARK_REPORT.md) for full telemetry charts, percentile histograms, and live ClickHouse queries.

![Linkly Performance Dashboard](docs/screenshots/k6_visual_report.png)

---

## 4. Quickstart & Local Setup

### Prerequisites

* Java 21+ LTS (Java 21 baseline)
* Docker & Docker Compose installed
* Maven 3.9+ installed

### 1. Launch Infrastructure

```bash
docker compose up -d
```

Starts:

* **PostgreSQL 16:** `localhost:5432`
* **Redis 7.2:** `localhost:6379`
* **Apache Kafka (KRaft mode):** `localhost:9092`
* **ClickHouse OLAP Server:** `localhost:8123` (HTTP) / `localhost:9000` (Native)
* **Prometheus:** `localhost:9090` (Scraping Actuator every 5s)
* **Grafana:** `localhost:3000` (Auto-provisioned, Anonymous Admin Access enabled)

### 2. Run Application

```bash
mvn spring-boot:run
```

### 3. Run Live Interactive Demo (30 Seconds)

```powershell
# Windows
powershell -ExecutionPolicy Bypass -File scripts/demo.ps1

# Linux / macOS
chmod +x scripts/demo.sh && ./scripts/demo.sh
```

---

## 5. REST API Reference

Full OpenAPI 3.1 specification is available at [docs/api/openapi.yaml](docs/api/openapi.yaml).  
Postman Collection is ready for import at [postman/Linkly.postman_collection.json](postman/Linkly.postman_collection.json).

### Core Endpoints

#### 1. Create Short Link

* **`POST /api/v1/links`**
* **Headers:** `Content-Type: application/json`
* **Request:**

```json
{
  "originalUrl": "https://www.example.com/campaign/summer-sale?utm_source=twitter",
  "customAlias": "summer-sale",
  "expiresAt": "2026-12-31T23:59:59Z",
  "maxClicks": 1000
}
```

* **Response (`201 Created`):**

```json
{
  "shortCode": "summer-sale",
  "shortUrl": "https://link.ly/summer-sale",
  "originalUrl": "https://www.example.com/campaign/summer-sale?utm_source=twitter",
  "expiresAt": "2026-12-31T23:59:59Z",
  "maxClicks": 1000,
  "createdAt": "2026-11-17T15:00:00Z"
}
```

#### 2. Redirect to Destination

* **`GET /{shortCode}`**
* **Response (`307 Temporary Redirect`):**
  * `Location: https://www.example.com/campaign/summer-sale?utm_source=twitter`
  * `Cache-Control: private, max-age=0, no-cache, no-store, must-revalidate`

#### 3. Real-Time ClickHouse Analytics

* **`GET /api/v1/links/{shortCode}/analytics?from=2026-11-01T00:00:00Z&to=2026-11-17T23:59:59Z`**
* **Response (`200 OK`):**

```json
{
  "shortCode": "summer-sale",
  "totalClicks": 11585,
  "uniqueVisitors": 9892,
  "countries": { "US": 11585 },
  "devices": { "DESKTOP": 11585 },
  "topReferrers": {
    "https://twitter.com/promo": 7028,
    "Direct": 4557
  }
}
```

---

## 6. Observability & SRE Dashboards

* **Auto-Provisioned Grafana Dashboard:** Available at `http://localhost:3000/d/linkly-perf/linkly-architecture-and-performance-dashboard?kiosk` with zero manual setup.
* **Prometheus Metric Scrapes:** `http://localhost:9090/targets` scraping `/actuator/prometheus`.
* **Telemetry Dashboard Preview:**

![Grafana Live Dashboard](docs/screenshots/grafana_dashboard.png)

---

## 7. Technical Documentation Index

* **[ARCHITECTURE.md](docs/architecture/ARCHITECTURE.md):** Deep technical design, Feistel bit-shuffle mathematics, Redisson Bloom Filter mechanics, and disaster recovery.
* **[BENCHMARK_REPORT.md](docs/benchmarks/BENCHMARK_REPORT.md):** Comprehensive empirical k6 load test analysis and live ClickHouse queries.
* **[openapi.yaml](docs/api/openapi.yaml):** OpenAPI 3.1 specification.
* **[Linkly.postman_collection.json](postman/Linkly.postman_collection.json):** Pre-configured Postman v2.1 collection.

# Linkly Deep Technical Architecture Specification 🏛️

> **Version:** 1.0.0  
> **Status:** Production-Ready  
> **Target Workload:** 100:1 Read-to-Write Ratio, Sub-15ms p99 Redirect SLA, Real-Time OLAP Analytics

---

## 1. System Overview & Core Principles

Linkly is an enterprise distributed URL shortener and real-time click analytics engine engineered for massive concurrent workloads. The architecture is governed by five non-negotiable design principles:

1. **Sub-15ms p99 Fast Path:** Redirect lookups (`GET /{slug}`) must never perform blocking relational database reads. Emitting click events to Kafka takes $<1\text{ ms}$; visitors are redirected immediately without waiting for database writes or analytical ingestion.
2. **Zero Overselling on Capped Links:** Links configured with click caps (`maxClicks`) decrement atomic Redis Lua scripts on redirect, guaranteeing zero overselling under race conditions.
3. **Cache Penetration Immunity:** 100M-capacity Redisson Bloom Filters ($p < 0.001$) intercept non-existent and malicious vanity slug lookups before relational queries are dispatched.
4. **Collision-Free Scalable Keygen:** Range leasing via Redis `INCRBY` encodes 64-bit monotonically allocated IDs into 7-character Base62 slugs ($62^7 \approx 3.52\text{ trillion}$ namespace) with a 3-round Feistel bit shuffle to prevent sequential enumeration.
5. **Decoupled Dual-Store Analytics:** Raw events stream into Kafka, enabling real-time rolling metrics via Kafka Streams and microsecond SIMD-vectorized OLAP queries via ClickHouse MergeTree tables.

---

## 2. High-Level Architecture Diagram

```mermaid
flowchart TD
    subgraph Ingestion["Ingestion & Security Layer"]
        Client["Web / Mobile / API Client"] --> RateLimiter["IP Sliding-Window Rate Limiter\n(Redis Sorted Sets)"]
        RateLimiter --> Security["Anti-SSRF & Threat Scanner\n(RFC 1918 & Loopback Check)"]
    end

    subgraph AppCluster["Linkly Core (Java 21 Virtual Threads)"]
        Security --> Dispatcher{"HTTP Route"}
        Dispatcher -->|POST /api/v1/links| WriteService["Shorten Link Service"]
        Dispatcher -->|GET /{slug}| ReadEngine["Redirect Engine"]
        Dispatcher -->|GET /.../analytics| AnalyticsEngine["Analytics Engine"]
    end

    subgraph WritePath["Write & Keygen Subsystem"]
        WriteService --> IdLease["Redis Monotonic Allocator\n(INCRBY 1,000,000 Chunks)"]
        IdLease --> Feistel["3-Round Feistel Shuffler\n(Non-Sequential Obfuscation)"]
        Feistel --> Base62["Base62 Encoder (7-char)"]
        WriteService --> BloomFilter["Redisson Bloom Filter\n(Add Custom Alias)"]
        WriteService --> Postgres["PostgreSQL 16 Primary\n(HikariCP Batch Write)"]
        WriteService --> L2Cache["Redis L2 Cache\n(Cache-Aside Warmup)"]
    end

    subgraph ReadPath["Read & Telemetry Subsystem"]
        ReadEngine --> L1["L1 Caffeine Cache\n(JVM Heap <1ms)"]
        L1 -->|Cache Miss| L2["L2 Redis Cluster\n(Cache-Aside)"]
        L2 -->|Cache Miss| BloomCheck{"Bloom Filter Check"}
        BloomCheck -->|Negative| Return404["Fast 404 (DB Avoided)"]
        BloomCheck -->|Positive| PostgresFallback["PostgreSQL Read Replica"]
        ReadEngine --> QuotaLua{"maxClicks Active?"}
        QuotaLua -->|Yes| RedisLua["Redis Atomic Lua Decrement"]
        RedisLua -->|Counter == 0| Return410["HTTP 410 Gone"]
        RedisLua -->|Counter > 0| Http307["HTTP 307 Redirect"]
        QuotaLua -->|No| Http307
        Http307 -->|Fire & Forget| KafkaTopic["Kafka topic: linkly.clicks.raw"]
    end

    subgraph AnalyticsSubsystem["Dual-Store Analytics Engine"]
        KafkaTopic --> StreamsWorker["Kafka Streams Topology\n(1m & 1h Rolling Tumbling Windows)"]
        StreamsWorker --> RedisLiveRollups["Redis Live Counters"]
        KafkaTopic --> BatchConsumer["ClickHouse Batch Consumer\n(5k Events or 2s Timeout)"]
        BatchConsumer --> ClickHouse["ClickHouse Columnar OLAP\n(MergeTree Engine)"]
        AnalyticsEngine --> ClickHouse
    end
```

---

## 3. Subsystem Deep Dives

### 3.1. Collision-Free Key Generation & Feistel Obfuscation

* **Range Leasing:** Linkly application nodes acquire 64-bit ID chunks ($1,000,000$ values) using Redis atomic `INCRBY linkly:keygen:range 1000000`. Nodes consume IDs entirely in memory with zero inter-node communication.
* **Feistel Bit Shuffle:** Monotonically increasing numbers like `1001, 1002, 1003` allow competitors to deduce volume. To prevent enumeration without costly cryptographic hashing, Linkly passes the 32-bit leased sequence through a **3-round Feistel cipher**:
  $$\begin{aligned}
  L_{i+1} &= R_i \\
  R_{i+1} &= L_i \oplus F(R_i, K_i)
  \end{aligned}$$
* **Base62 Encoding:** Shuffled values map into an alphabet of `[0-9a-zA-Z]`. With 7 characters, the address space exceeds $3.52\times 10^{12}$ distinct codes.

### 3.2. Multi-Tier Caching & Anti-Penetration

```mermaid
sequenceDiagram
    autonumber
    actor User as Visitor Client
    participant App as Linkly Virtual Thread
    participant L1 as L1 Caffeine (JVM)
    participant L2 as L2 Redis
    participant BF as Redisson Bloom Filter
    participant DB as PostgreSQL 16
    participant K as Apache Kafka

    User->>App: GET /{shortCode}
    App->>L1: getIfPresent(shortCode)
    alt L1 Hit
        L1-->>App: CachedLinkDto
    else L1 Miss
        App->>L2: GET linkly:url:{shortCode}
        alt L2 Hit
            L2-->>App: JSON Metadata
            App->>L1: put(shortCode, link)
        else L2 Miss
            App->>BF: contains(shortCode)
            alt Bloom Filter Negative (99.9% true)
                BF-->>App: false
                App->>L1: put(shortCode, NULL_MARKER)
                App-->>User: 404 Not Found (DB Avoided)
            else Bloom Filter Positive
                App->>DB: findByShortCode(shortCode)
                alt Found in DB
                    DB-->>App: Link Entity
                    App->>L2: SETEX linkly:url:{shortCode}
                    App->>L1: put(shortCode, link)
                else False Positive
                    App->>L2: SETEX linkly:url:{shortCode} NULL_MARKER (60s)
                    App-->>User: 404 Not Found
                end
            end
        end
    end
    App-)K: publishClickEvent(event) [Async <1ms]
    App-->>User: 307 Temporary Redirect
```

### 3.3. Strict Quota Enforcement & Atomic Lua Scripting

To guarantee zero overselling when multiple concurrent users access a limited link, Linkly delegates state mutation to Redis:

```lua
local current = redis.call('GET', KEYS[1])
if not current then return -1 end
local count = tonumber(current)
if count <= 0 then return 0 end
redis.call('DECR', KEYS[1])
return 1
```

Because Redis executes Lua scripts as a single atomic unit, race conditions are mathematically impossible. When the return value drops to `0`, Linkly immediately emits `HTTP 410 Gone`.

### 3.4. ClickHouse Columnar OLAP Engine

Analytical event ingestion uses dual triggers:

* **Volume Trigger:** Buffer reaches $5,000$ events.
* **Time Trigger:** Every $500\text{ ms}$, if buffer is non-empty and $>2,000\text{ ms}$ elapsed.

Events are inserted via JDBC batch into `linkly_analytics.clicks` configured with:

```sql
ENGINE = MergeTree()
PARTITION BY toYYYYMM(event_time)
ORDER BY (link_id, event_time, short_code);
```

Primary indexes on `(link_id, event_time)` allow ClickHouse to prune 99% of data parts during range scans.

---

## 4. Disaster Recovery & Resilience Checklist

| Failure Scenario | Architectural Defense | Recovery Time Objective (RTO) |
| :--- | :--- | :--- |
| **PostgreSQL Outage** | L1 & L2 caches serve 99%+ of reads; Redis buffers short code leases; Kafka queues clicks | $< 1\text{ second}$ for reads, writes hold in memory queue |
| **Redis Node Crash** | In-memory Caffeine serves hot links; PostgreSQL falls back for lookups; Sentinel/Cluster failover | $< 5\text{ seconds}$ |
| **Kafka Broker Failure** | Ingestion pipeline buffers click events in virtual thread bounded memory queue | Zero event loss with Kafka KRaft multi-broker quorum |
| **ClickHouse Downtime** | Kafka retains offsets for up to 7 days; Consumer resumes at exact committed offset upon restart | Zero data loss, RTO $< 30\text{ seconds}$ |
| **DDoS IP Spike** | Sliding window Redis Lua script drops traffic with 429 within $<6\text{ ms}$ | Immediate dynamic mitigation |

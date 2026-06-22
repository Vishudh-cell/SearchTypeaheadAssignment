# Search Typeahead System (Java & Spring Boot)

This repository contains a high-performance **Search Typeahead System** built in **Java 21** using **Spring Boot 3.x**, **Hibernate/JPA**, and an **H2 In-Memory Database**. 

It implements a distributed cache layer with consistent hashing, recency-aware query ranking, and asynchronous batched writes to satisfy the requirements of the System Design Assignment.

---

## 1. Architecture Explanation

The system separates read operations (which require sub-millisecond latencies) from write operations (which involve heavy database writes and can be deferred/aggregated).

### Component Block Diagram
```mermaid
graph TD
    User([User Browser]) -->|1. Type with 50ms Debounce| UI[Web Frontend]
    UI -->|2. GET /suggest| SugEngine[Suggestion Service]
    SugEngine -->|3. Get node for prefix| Ring[Consistent Hashing Ring]
    Ring -.->|4. Maps to| Cache[Simulated Distributed Cache]
    Cache -->|5. Hit| UI
    Cache -->|6. Miss| DB[(H2 Database)]
    DB -->|7. Load & Rank| SugEngine
    SugEngine -->|8. Populate Cache| Cache
    
    User -->|9. Submit Search| UI
    UI -->|10. POST /search| Queue[Concurrent Write Queue]
    Queue -->|11. 5s Schedule Buffer| Aggregator[In-Memory Aggregator]
    Aggregator -->|12. Batch Write| DB
    Aggregator -->|13. Invalidate| Cache
```

### Flow 1: Typeahead Suggestions (Read Path)
1. **Debounce (50ms):** The client UI captures user input and debounces it by 50ms to prevent flooding the backend with unnecessary requests.
2. **Consistent Hashing Ring:** When a request reaches `GET /suggest?q=<prefix>`, the prefix string is passed to the `HashingRing`. Using an MD5 hash, it resolves which of the virtual cache nodes holds the cache partition for that prefix.
3. **Cache Lookup:** The system queries the designated `CacheNode` (out of 3 simulated nodes).
   * **Cache Hit:** If the entry exists and hasn't expired (TTL = 60s), suggestions are returned immediately.
   * **Cache Miss:** If it's a miss, the system queries the H2 Database for matching records, computes the suggestions list, updates the designated cache node, and returns the result.

### Flow 2: Search Submission & Batching (Write Path)
1. **Queueing:** When a user submits a search (`POST /search`), it is pushed to a thread-safe queue (`ConcurrentLinkedQueue`) inside the `BatchWriteService`. The API returns a dummy response `{"message": "Searched"}` immediately.
2. **Aggregated Flush:** Every 5 seconds, a scheduled background task drains the queue. It aggregates duplicate terms in memory (e.g. 10 submissions for "iphone" are grouped into a single map entry `{"iphone": 10}`).
3. **Batch Update:** The service updates the overall count in the database in a single batch transaction.
4. **Cache Invalidation:** For each updated query text, the service invalidates its cached prefixes and substrings in the cache cluster to prevent serving stale data.

---

## 2. Design Choices & Trade-Offs

| Component | Design Choice | Rationale | Trade-offs |
| :--- | :--- | :--- | :--- |
| **Primary DB** | H2 In-Memory Database | Provides standard SQL schema support, indexing, JPA repository compatibility, and zero-configuration local running. | Data is reset on application shutdown (acceptable for demo). |
| **Cache Layer** | Simulated Concurrent Cache Nodes | Simulates a multi-node Memcached/Redis cluster in-memory, tracking hit/miss statistics per node. | Kept in application memory space instead of separate TCP nodes. |
| **Routing** | MD5 Consistent Hashing Ring | Virtual nodes (20 replicas per node) are mapped to a `TreeMap` circle. Minimizes cache redistribution on node scale-up. | MD5 hash calculations introduce minor CPU overhead. |
| **Write Path** | In-Memory Batch Buffer | Collapses duplicate write requests into a single database update transaction every 5 seconds. | If the application crashes before flushing, the buffered searches from the last 5 seconds are lost (durability trade-off for write throughput). |

---

## 3. Recency-Aware Ranking Algorithm

### The Scoring Formula
Suggestions can be sorted using two algorithms (controlled by a togglable parameter in the UI):
1. **Basic (Lifetime Counts):** `Score = LifetimeCount`
2. **Enhanced (Recency-Aware):** `Score = LifetimeCount + (RecentCount * 20000)`

Here, `RecentCount` is the number of times the query has been searched in the **last 2 minutes**. We apply a large multiplier (`20000`) so that a query undergoing a sudden surge in popularity will immediately jump to the top of suggestions, overriding historically popular queries.

### Mitigating Transient Over-ranking
To prevent temporary spikes from permanently over-ranking queries:
* Recent searches are stored in a database table with timestamps.
* A background scheduler sweeps this table every 60 seconds, deleting events older than 2 minutes.
* As these events expire, the recency-aware score decays back to the baseline lifetime count.

---

## 4. API Documentation

### 1. Get Suggestions
Returns up to 10 suggestions matching the typed prefix, sorted by score.

* **URL:** `/suggest`
* **Method:** `GET`
* **Query Parameters:**
  * `q` (string, default: `""`): The prefix query. If empty, returns top overall searches.
  * `mode` (string, default: `"basic"`): Either `basic` (overall count) or `enhanced` (recency-aware).
* **Success Response (200 OK):**
  ```json
  [
    { "queryText": "iphone 15", "score": 85000.0 },
    { "queryText": "iphone charger", "score": 60000.0 }
  ]
  ```

### 2. Submit Search
Queues a search query for batch processing.

* **URL:** `/search`
* **Method:** `POST`
* **Request Body:**
  ```json
  { "query": "imac pro" }
  ```
* **Success Response (200 OK):**
  ```json
  { "message": "Searched" }
  ```

### 3. Debug Cache Routing
Shows which cache node is responsible for a given prefix and its current cache status.

* **URL:** `/cache/debug`
* **Method:** `GET`
* **Query Parameters:**
  * `prefix` (string, required): The prefix to route.
* **Success Response (200 OK):**
  ```json
  {
    "prefix": "iph",
    "nodeResponsible": "CacheNode-2",
    "status": "HIT",
    "hash": "-4723985012356782390"
  }
  ```

### 4. Fetch Telemetry Metrics
Returns telemetry statistics for the system dashboard.

* **URL:** `/metrics`
* **Method:** `GET`
* **Success Response (200 OK):**
  ```json
  {
    "dbReads": 142,
    "dbWrites": 12,
    "cacheHits": 85,
    "cacheMisses": 15,
    "cacheHitRate": 85.0,
    "batchBufferSize": 0,
    "batchTotalSubmissions": 120,
    "batchTotalDbWrites": 12,
    "batchWriteReduction": 90.0,
    "p50Latency": 1.0,
    "p95Latency": 2.0,
    "p99Latency": 4.0,
    "cacheNodes": [
      { "id": "CacheNode-1", "hits": 24, "misses": 5, "keys": ["ja", "sp"] }
    ]
  }
  ```

---

## 5. Dataset Source & Setup

A pre-populated dataset containing **26 search queries** with historical counts ranging from `10,000` to `100,000` is seeded automatically on startup using [data.sql](src/main/resources/data.sql).

Example initial records:
* `iphone`: 100,000
* `iphone 15`: 85,000
* `ipad pro`: 45,000
* `java tutorial`: 40,000
* `system design interview`: 55,000

---

## 6. How to Run Locally

### Prerequisites
* **Java Development Kit (JDK 21)** or higher.
* **Apache Maven 3.9** or higher.

### Command Execution
1. Clone or unpack the project.
2. Navigate to the root directory containing `pom.xml`.
3. Build and compile:
   ```bash
   mvn clean compile
   ```
4. Run tests:
   ```bash
   mvn test
   ```
5. Run the Spring Boot application:
   ```bash
   mvn spring-boot:run
   ```
6. Open your browser and navigate to:
   👉 **[http://localhost:8080](http://localhost:8080)**

---

## 7. Telemetry & Performance Reporting

The visual dashboard provides real-time telemetry metrics:
1. **Latency (P50/P95/P99):** Tracks request latency dynamically.
2. **Cache Hit Rate:** Computes `Hits / (Hits + Misses)` overall and shows active cached keys.
3. **Database Read/Write Telemetry:** Tracks exact database operations.
4. **Write-reduction ratio:** Shows the efficacy of the Batch Writer buffer (typically `85%+` write reduction during heavy traffic).
5. **Real-time Routing Trace:** Provides a scrolling console printout showing the routing decisions for each character pressed.

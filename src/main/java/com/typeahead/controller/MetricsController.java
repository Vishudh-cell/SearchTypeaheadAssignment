package com.typeahead.controller;

import com.typeahead.service.BatchWriteService;
import com.typeahead.service.CacheService;
import com.typeahead.service.DatabaseService;
import com.typeahead.service.HashingRing;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.stream.Collectors;

@RestController
public class MetricsController {

    @Autowired
    private DatabaseService databaseService;

    @Autowired
    private CacheService cacheService;

    @Autowired
    private BatchWriteService batchWriteService;

    @Autowired
    private SuggestController suggestController;

    @Autowired
    private HashingRing hashingRing;

    @GetMapping("/metrics")
    public Map<String, Object> getMetrics() {
        Map<String, Object> metrics = new HashMap<>();

        // DB Stats
        long dbReads = databaseService.getReadCount();
        long dbWrites = databaseService.getWriteCount();
        metrics.put("dbReads", dbReads);
        metrics.put("dbWrites", dbWrites);

        // Cache Stats
        long totalHits = 0;
        long totalMisses = 0;
        List<Map<String, Object>> nodeDetails = new ArrayList<>();
        for (CacheService.CacheNode node : cacheService.getNodes().values()) {
            totalHits += node.hitCount.get();
            totalMisses += node.missCount.get();

            Map<String, Object> nd = new HashMap<>();
            nd.put("id", node.id);
            nd.put("hits", node.hitCount.get());
            nd.put("misses", node.missCount.get());
            // Filter out expired items
            List<String> keys = node.store.entrySet().stream()
                    .filter(e -> !e.getValue().isExpired())
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toList());
            nd.put("keys", keys);
            nodeDetails.add(nd);
        }
        metrics.put("cacheHits", totalHits);
        metrics.put("cacheMisses", totalMisses);
        double hitRate = (totalHits + totalMisses) == 0 ? 0.0 : (double) totalHits / (totalHits + totalMisses) * 100.0;
        metrics.put("cacheHitRate", hitRate);
        metrics.put("cacheNodes", nodeDetails);

        // Batch writes stats
        metrics.put("batchBufferSize", batchWriteService.getBufferSize());
        metrics.put("batchTotalSubmissions", batchWriteService.getTotalSubmissions());
        metrics.put("batchTotalDbWrites", batchWriteService.getTotalDatabaseWrites());
        metrics.put("batchWriteReduction", batchWriteService.getWriteReductionPercentage());

        // Latency percentiles
        List<Long> latencies = suggestController.getLatencySamples();
        metrics.put("p50Latency", getPercentile(latencies, 50));
        metrics.put("p95Latency", getPercentile(latencies, 95));
        metrics.put("p99Latency", getPercentile(latencies, 99));

        // Hash Ring details
        List<Map<String, Object>> ringDetails = new ArrayList<>();
        hashingRing.getCircle().forEach((hash, node) -> {
            Map<String, Object> rd = new HashMap<>();
            rd.put("hash", hash.toString());
            rd.put("node", node);
            ringDetails.add(rd);
        });
        metrics.put("hashRing", ringDetails);

        return metrics;
    }

    @PostMapping("/metrics/reset")
    public Map<String, String> resetMetrics() {
        databaseService.resetCounts();
        cacheService.invalidateAll();
        batchWriteService.resetMetrics();
        return Map.of("message", "Metrics reset successfully");
    }

    private double getPercentile(List<Long> values, double percentile) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index).doubleValue();
    }
}

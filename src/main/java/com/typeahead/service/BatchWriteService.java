package com.typeahead.service;

import com.typeahead.model.SearchEvent;
import com.typeahead.model.SearchQuery;
import com.typeahead.repository.EventRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class BatchWriteService {

    @Autowired
    private DatabaseService databaseService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private CacheService cacheService;

    private final Queue<String> writeBuffer = new ConcurrentLinkedQueue<>();
    private final AtomicLong totalSubmissions = new AtomicLong(0);
    private final AtomicLong totalDatabaseWrites = new AtomicLong(0);

    public void submitSearch(String query) {
        if (query == null || query.trim().isEmpty()) {
            return;
        }
        String normalized = query.trim().toLowerCase();
        writeBuffer.add(normalized);
        totalSubmissions.incrementAndGet();
    }

    public int getBufferSize() {
        return writeBuffer.size();
    }

    public long getTotalSubmissions() {
        return totalSubmissions.get();
    }

    public long getTotalDatabaseWrites() {
        return totalDatabaseWrites.get();
    }

    public double getWriteReductionPercentage() {
        long submissions = totalSubmissions.get();
        if (submissions == 0) return 0.0;
        long writesSaved = submissions - totalDatabaseWrites.get();
        return (double) writesSaved / submissions * 100.0;
    }

    public void resetMetrics() {
        totalSubmissions.set(0);
        totalDatabaseWrites.set(0);
        writeBuffer.clear();
    }

    @Scheduled(fixedRate = 5000) // Flush every 5 seconds
    @Transactional
    public void flushBuffer() {
        if (writeBuffer.isEmpty()) {
            return;
        }

        // Drain the buffer
        List<String> queriesToProcess = new ArrayList<>();
        String q;
        while ((q = writeBuffer.poll()) != null) {
            queriesToProcess.add(q);
        }

        if (queriesToProcess.isEmpty()) {
            return;
        }

        // Aggregate counts in memory
        Map<String, Integer> aggregationMap = new HashMap<>();
        List<SearchEvent> eventsToSave = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (String query : queriesToProcess) {
            aggregationMap.put(query, aggregationMap.getOrDefault(query, 0) + 1);
            
            // Also create a search event for recency-aware ranking
            eventsToSave.add(SearchEvent.builder()
                    .queryText(query)
                    .timestamp(now)
                    .build());
        }

        // Save events to db (in batch)
        eventRepository.saveAll(eventsToSave);

        // Update queries in db
        for (Map.Entry<String, Integer> entry : aggregationMap.entrySet()) {
            String queryText = entry.getKey();
            int increment = entry.getValue();

            Optional<SearchQuery> existing = databaseService.findByQueryText(queryText);
            if (existing.isPresent()) {
                SearchQuery sq = existing.get();
                sq.setSearchCount(sq.getSearchCount() + increment);
                databaseService.save(sq);
            } else {
                SearchQuery sq = SearchQuery.builder()
                        .queryText(queryText)
                        .searchCount((long) increment)
                        .build();
                databaseService.save(sq);
            }
            totalDatabaseWrites.incrementAndGet();

            // Invalidate the cache for this query's prefix and its substrings
            for (int i = 1; i <= queryText.length(); i++) {
                cacheService.invalidatePrefix(queryText.substring(0, i));
            }
        }
    }
}

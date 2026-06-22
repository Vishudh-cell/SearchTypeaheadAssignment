package com.typeahead.service;

import com.typeahead.model.SearchEvent;
import com.typeahead.model.SearchQuery;
import com.typeahead.model.Suggestion;
import com.typeahead.repository.EventRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class SuggestionService {

    @Autowired
    private DatabaseService databaseService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private CacheService cacheService;

    private static final double RECENCY_WEIGHT = 20000.0;
    private static final int RECENCY_WINDOW_MINUTES = 2;

    public List<Suggestion> getSuggestions(String prefix, String mode) {
        if (prefix == null) {
            prefix = "";
        }
        String cleanPrefix = prefix.trim().toLowerCase();
        String activeMode = (mode != null && mode.equalsIgnoreCase("enhanced")) ? "enhanced" : "basic";
        String cacheKey = cleanPrefix + ":" + activeMode;

        // Try Cache first
        List<Suggestion> cached = cacheService.getSuggestions(cacheKey);
        if (cached != null) {
            return cached;
        }

        // Cache Miss: Query DB and calculate suggestions
        List<SearchQuery> allMatches;
        if (cleanPrefix.isEmpty()) {
            // If empty prefix, show top trending searches (overall top searches)
            allMatches = databaseService.findAll();
        } else {
            allMatches = databaseService.findByQueryTextStartingWith(cleanPrefix);
        }

        List<Suggestion> suggestions;
        if (activeMode.equals("basic")) {
            // Sort by overall count
            suggestions = allMatches.stream()
                    .map(q -> new Suggestion(q.getQueryText(), q.getSearchCount().doubleValue()))
                    .sorted(Comparator.comparingDouble(Suggestion::getScore).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
        } else {
            // Enhanced Mode (Recency-aware)
            // Fetch recent search events in the last 2 minutes
            LocalDateTime threshold = LocalDateTime.now().minusMinutes(RECENCY_WINDOW_MINUTES);
            List<SearchEvent> recentEvents = eventRepository.findByTimestampAfter(threshold);

            // Group recent events by query
            Map<String, Long> recentCounts = recentEvents.stream()
                    .collect(Collectors.groupingBy(
                            event -> event.getQueryText().toLowerCase(),
                            Collectors.counting()
                    ));

            suggestions = allMatches.stream()
                    .map(q -> {
                        String queryText = q.getQueryText().toLowerCase();
                        double historicalCount = q.getSearchCount().doubleValue();
                        double recentCount = recentCounts.getOrDefault(queryText, 0L).doubleValue();
                        double combinedScore = historicalCount + (recentCount * RECENCY_WEIGHT);
                        return new Suggestion(q.getQueryText(), combinedScore);
                    })
                    .sorted(Comparator.comparingDouble(Suggestion::getScore).reversed())
                    .limit(10)
                    .collect(Collectors.toList());
        }

        // Put to Cache
        cacheService.putSuggestions(cacheKey, suggestions);

        return suggestions;
    }

    // Background job to clean up old search events to prevent infinite database growth
    @Scheduled(fixedRate = 60000) // Run every 1 minute
    public void cleanupOldEvents() {
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(RECENCY_WINDOW_MINUTES);
        eventRepository.deleteByTimestampBefore(threshold);
    }
}

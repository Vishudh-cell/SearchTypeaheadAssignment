package com.typeahead.controller;

import com.typeahead.model.Suggestion;
import com.typeahead.service.SuggestionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

@RestController
public class SuggestController {

    @Autowired
    private SuggestionService suggestionService;

    // Queue to hold latency samples of last 200 suggest requests
    private final Queue<Long> latencySamples = new ConcurrentLinkedQueue<>();
    private static final int MAX_SAMPLES = 200;

    @GetMapping("/suggest")
    public List<Suggestion> suggest(
            @RequestParam(value = "q", required = false, defaultValue = "") String query,
            @RequestParam(value = "mode", required = false, defaultValue = "basic") String mode) {
        
        long startTime = System.nanoTime();
        try {
            return suggestionService.getSuggestions(query, mode);
        } finally {
            long durationNs = System.nanoTime() - startTime;
            long durationMs = durationNs / 1_000_000;
            latencySamples.add(Math.max(durationMs, 1)); // At least 1ms for display
            if (latencySamples.size() > MAX_SAMPLES) {
                latencySamples.poll();
            }
        }
    }

    public List<Long> getLatencySamples() {
        return new ArrayList<>(latencySamples);
    }
}

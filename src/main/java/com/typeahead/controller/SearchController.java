package com.typeahead.controller;

import com.typeahead.service.BatchWriteService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class SearchController {

    @Autowired
    private BatchWriteService batchWriteService;

    public static class SearchRequest {
        private String query;

        public String getQuery() {
            return query;
        }

        public void setQuery(String query) {
            this.query = query;
        }
    }

    @PostMapping("/search")
    public Map<String, String> search(@RequestBody SearchRequest request) {
        if (request != null && request.getQuery() != null) {
            batchWriteService.submitSearch(request.getQuery());
        }
        return Map.of("message", "Searched");
    }
}

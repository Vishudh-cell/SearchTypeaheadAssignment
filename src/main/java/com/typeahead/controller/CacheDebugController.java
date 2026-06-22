package com.typeahead.controller;

import com.typeahead.service.CacheService;
import com.typeahead.service.HashingRing;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
public class CacheDebugController {

    @Autowired
    private HashingRing hashingRing;

    @Autowired
    private CacheService cacheService;

    @GetMapping("/cache/debug")
    public Map<String, Object> debugCache(@RequestParam("prefix") String prefix) {
        String cleanPrefix = prefix.trim().toLowerCase();
        String nodeResponsible = hashingRing.getNode(cleanPrefix);

        boolean isHit = false;
        if (nodeResponsible != null) {
            CacheService.CacheNode node = cacheService.getNodes().get(nodeResponsible);
            if (node != null && node.store.containsKey(cleanPrefix)) {
                CacheService.CacheEntry entry = node.store.get(cleanPrefix);
                if (entry != null && !entry.isExpired()) {
                    isHit = true;
                }
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("prefix", prefix);
        result.put("nodeResponsible", nodeResponsible != null ? nodeResponsible : "None");
        result.put("status", isHit ? "HIT" : "MISS");
        result.put("hash", String.valueOf(hashingRing.getHash(cleanPrefix)));
        return result;
    }
}

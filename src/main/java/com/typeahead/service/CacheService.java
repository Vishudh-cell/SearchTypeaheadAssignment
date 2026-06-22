package com.typeahead.service;

import com.typeahead.model.Suggestion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class CacheService {

    @Autowired
    private HashingRing hashingRing;

    public static class CacheEntry {
        public final List<Suggestion> suggestions;
        public final long expiryTime;

        public CacheEntry(List<Suggestion> suggestions, long ttlMs) {
            this.suggestions = suggestions;
            this.expiryTime = System.currentTimeMillis() + ttlMs;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > expiryTime;
        }
    }

    public static class CacheNode {
        public final String id;
        public final Map<String, CacheEntry> store = new ConcurrentHashMap<>();
        public final AtomicLong hitCount = new AtomicLong(0);
        public final AtomicLong missCount = new AtomicLong(0);

        public CacheNode(String id) {
            this.id = id;
        }

        public List<Suggestion> get(String key) {
            CacheEntry entry = store.get(key);
            if (entry == null) {
                missCount.incrementAndGet();
                return null;
            }
            if (entry.isExpired()) {
                store.remove(key);
                missCount.incrementAndGet();
                return null;
            }
            hitCount.incrementAndGet();
            return entry.suggestions;
        }

        public void put(String key, List<Suggestion> value, long ttlMs) {
            store.put(key, new CacheEntry(value, ttlMs));
        }

        public void evict(String key) {
            store.remove(key);
        }

        public void clear() {
            store.clear();
            hitCount.set(0);
            missCount.set(0);
        }
    }

    private final Map<String, CacheNode> nodes = new ConcurrentHashMap<>();
    private static final long DEFAULT_TTL_MS = 60000; // 1 minute TTL

    @PostConstruct
    public void init() {
        // Initialize 3 cache nodes
        addCacheNode("CacheNode-1");
        addCacheNode("CacheNode-2");
        addCacheNode("CacheNode-3");
    }

    public void addCacheNode(String nodeId) {
        nodes.put(nodeId, new CacheNode(nodeId));
        hashingRing.addNode(nodeId);
    }

    public void removeCacheNode(String nodeId) {
        nodes.remove(nodeId);
        hashingRing.removeNode(nodeId);
    }

    public List<Suggestion> getSuggestions(String prefix) {
        String nodeId = hashingRing.getNode(prefix);
        if (nodeId == null) return null;
        CacheNode node = nodes.get(nodeId);
        if (node == null) return null;
        return node.get(prefix);
    }

    public void putSuggestions(String prefix, List<Suggestion> suggestions) {
        String nodeId = hashingRing.getNode(prefix);
        if (nodeId == null) return;
        CacheNode node = nodes.get(nodeId);
        if (node != null) {
            node.put(prefix, suggestions, DEFAULT_TTL_MS);
        }
    }

    public void invalidatePrefix(String prefix) {
        String nodeId = hashingRing.getNode(prefix);
        if (nodeId != null) {
            CacheNode node = nodes.get(nodeId);
            if (node != null) {
                node.evict(prefix);
            }
        }
    }

    public void invalidateAll() {
        for (CacheNode node : nodes.values()) {
            node.clear();
        }
    }

    public Map<String, CacheNode> getNodes() {
        return nodes;
    }
}

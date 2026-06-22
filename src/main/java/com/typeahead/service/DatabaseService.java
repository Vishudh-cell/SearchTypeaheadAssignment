package com.typeahead.service;

import com.typeahead.model.SearchQuery;
import com.typeahead.repository.QueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class DatabaseService {

    @Autowired
    private QueryRepository queryRepository;

    private final AtomicLong readCount = new AtomicLong(0);
    private final AtomicLong writeCount = new AtomicLong(0);

    public long getReadCount() {
        return readCount.get();
    }

    public long getWriteCount() {
        return writeCount.get();
    }

    public void resetCounts() {
        readCount.set(0);
        writeCount.set(0);
    }

    public Optional<SearchQuery> findByQueryText(String queryText) {
        readCount.incrementAndGet();
        return queryRepository.findByQueryText(queryText);
    }

    public List<SearchQuery> findByQueryTextStartingWith(String prefix) {
        readCount.incrementAndGet();
        return queryRepository.findByQueryTextStartingWithIgnoreCase(prefix);
    }

    public List<SearchQuery> findAll() {
        readCount.incrementAndGet();
        return queryRepository.findAll();
    }

    public SearchQuery save(SearchQuery query) {
        writeCount.incrementAndGet();
        return queryRepository.save(query);
    }

    public void saveAll(Iterable<SearchQuery> queries) {
        int count = 0;
        for (SearchQuery q : queries) {
            queryRepository.save(q);
            count++;
        }
        writeCount.addAndGet(count);
    }
}

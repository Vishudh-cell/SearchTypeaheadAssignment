package com.typeahead.repository;

import com.typeahead.model.SearchQuery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QueryRepository extends JpaRepository<SearchQuery, Long> {
    Optional<SearchQuery> findByQueryText(String queryText);
    List<SearchQuery> findByQueryTextStartingWithIgnoreCase(String prefix);
}

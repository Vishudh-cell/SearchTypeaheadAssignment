package com.typeahead.repository;

import com.typeahead.model.SearchEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface EventRepository extends JpaRepository<SearchEvent, Long> {
    List<SearchEvent> findByTimestampAfter(LocalDateTime timestamp);
    void deleteByTimestampBefore(LocalDateTime timestamp);
}

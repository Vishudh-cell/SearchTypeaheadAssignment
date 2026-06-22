package com.typeahead.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "search_queries", indexes = {
    @Index(name = "idx_query_text", columnList = "queryText", unique = true)
})
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SearchQuery {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String queryText;

    @Column(nullable = false)
    private Long searchCount;
}

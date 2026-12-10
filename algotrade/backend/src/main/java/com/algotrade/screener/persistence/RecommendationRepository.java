package com.algotrade.screener.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecommendationRepository extends JpaRepository<Recommendation, Long> {

    boolean existsBySignalKey(String signalKey);

    List<Recommendation> findTop100ByOrderByGeneratedAtDesc();
}

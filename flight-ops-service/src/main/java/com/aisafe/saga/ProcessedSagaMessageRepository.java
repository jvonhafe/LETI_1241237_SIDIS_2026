package com.aisafe.saga;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedSagaMessageRepository extends JpaRepository<ProcessedSagaMessage, String> {
}
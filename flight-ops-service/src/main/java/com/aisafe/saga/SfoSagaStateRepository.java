package com.aisafe.saga;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SfoSagaStateRepository extends JpaRepository<SfoSagaState, String> {
}
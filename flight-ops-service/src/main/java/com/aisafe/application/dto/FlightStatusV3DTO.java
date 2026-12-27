package com.aisafe.application.dto;

import java.time.Instant;

public record FlightStatusV3DTO(
        String code,       // ex.: "OPS_T2_PENDING", "OPS_T3_PENDING", "OPS_SCHEDULED", "OPS_CANCELLED"
        String reason,
        Instant changedAt
) {}
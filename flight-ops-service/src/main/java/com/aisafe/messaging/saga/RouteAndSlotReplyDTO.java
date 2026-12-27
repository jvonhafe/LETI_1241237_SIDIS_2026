package com.aisafe.messaging.saga;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RouteAndSlotReplyDTO(
        String sagaId,
        String messageId,
        String commandType,      // "T2_RESERVE" ou "T2_RELEASE"
        boolean approved,
        String reason,           // motivo de rejeicao (ex.: R0 night curfew)
        String originIata,
        String destinationIata,  // pode ser null no T2_RELEASE e em Sagas repetidas
        Instant occurredAt       // suporta ISO-8601 UTC ate 9 casas decimais
) {}
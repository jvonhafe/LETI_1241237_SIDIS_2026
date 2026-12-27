package com.aisafe.eventsourcing;

public class ConcurrencyConflictException extends RuntimeException {
    public ConcurrencyConflictException(String aggregateId, long expectedVersion) {
        super("Conflito de concorrência otimista na aeronave " + aggregateId + " (versão esperada: " + expectedVersion + ").");
    }
}
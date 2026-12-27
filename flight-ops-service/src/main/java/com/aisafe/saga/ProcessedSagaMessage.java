package com.aisafe.saga;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "processed_saga_messages")
public class ProcessedSagaMessage {

    @Id
    private String messageId;
    private String sagaId;
    private String step;
    private Instant processedAt;

    protected ProcessedSagaMessage() {}

    public ProcessedSagaMessage(String messageId, String sagaId, String step) {
        this.messageId = messageId;
        this.sagaId = sagaId;
        this.step = step;
        this.processedAt = Instant.now();
    }

    public String getMessageId() { return messageId; }
    public String getSagaId() { return sagaId; }
    public String getStep() { return step; }
    public Instant getProcessedAt() { return processedAt; }
}
package com.aisafe.saga;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "processed_saga_messages")
@Getter
@NoArgsConstructor
public class ProcessedSagaMessage {

    @Id
    @Column(name = "message_id", nullable = false)
    private String messageId;

    @Column(name = "saga_id", nullable = false)
    private String sagaId;

    @Column(name = "step", nullable = false)
    private String step;

    @Column(name = "reply_json", nullable = false, columnDefinition = "TEXT")
    private String replyJson;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    public ProcessedSagaMessage(String messageId, String sagaId, String step, String replyJson, Instant processedAt) {
        this.messageId = messageId;
        this.sagaId = sagaId;
        this.step = step;
        this.replyJson = replyJson;
        this.processedAt = processedAt;
    }
}
package com.jay.productservice.product;

import java.time.Instant;

public record ProductChangedEvent(Long productId, Action action, String actor, Instant occurredAt) {

    public enum Action {
        CREATED,
        UPDATED,
        DELETED
    }

    public static ProductChangedEvent of(Long productId, Action action, String actor) {
        return new ProductChangedEvent(productId, action, actor, Instant.now());
    }
}

package com.jay.productservice.product;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Writes the catalogue audit trail off the request thread and only once the
 * transaction has committed, so a slow or failing sink can never roll back or
 * delay the write the client is waiting on.
 * <p>
 * Today the sink is the application log; the same hook is where a message
 * broker or analytics pipeline would be plugged in.
 */
@Component
public class ProductChangeListener {

    private static final Logger log = LoggerFactory.getLogger(ProductChangeListener.class);

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProductChanged(ProductChangedEvent event) {
        log.info("audit product_id={} action={} actor={} at={}",
                event.productId(), event.action(), event.actor(), event.occurredAt());
    }
}

package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Bounded, restart-safe polling; the persisted due time and lock deduplicate concurrent triggers. */
@Configuration
@EnableScheduling
public class PayzyReconciler {
    private final PayzyProperties properties;
    private final PaymentTransactionRepository payments;
    private final PayzyPaymentService service;
    public PayzyReconciler(PayzyProperties properties, PaymentTransactionRepository payments, PayzyPaymentService service) {
        this.properties = properties; this.payments = payments; this.service = service;
    }
    @Scheduled(fixedDelayString = "${app.payzy.reconcile-interval-ms:60000}")
    public void reconcile() {
        if (!properties.isReconciliationEnabled()) return;
        for (var p : payments.findDue(LocalDateTime.now(ZoneOffset.UTC), PageRequest.of(0, 20))) {
            try { service.verifyOrder(p.getOrderId(), false); }
            catch (RuntimeException ignored) { /* Persisted due time permits retry; no provider data in logs. */ }
        }
    }
}

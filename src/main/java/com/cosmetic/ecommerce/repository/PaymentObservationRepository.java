package com.cosmetic.ecommerce.repository;

import com.cosmetic.ecommerce.entity.PaymentObservation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface PaymentObservationRepository extends JpaRepository<PaymentObservation, Long> {
    Optional<PaymentObservation> findByProviderReference(String reference);
    java.util.List<PaymentObservation> findByPaymentIdOrderByObservedAtAsc(Long paymentId);
}

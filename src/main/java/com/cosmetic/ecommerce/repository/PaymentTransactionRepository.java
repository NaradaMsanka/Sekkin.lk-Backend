package com.cosmetic.ecommerce.repository;

import com.cosmetic.ecommerce.entity.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {
    Optional<PaymentTransaction> findByOrderId(Long orderId);
    Optional<PaymentTransaction> findByPaymentReference(String paymentReference);
    List<PaymentTransaction> findAllByOrderByCreatedAtDesc();
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentTransaction p where p.orderId = :orderId")
    Optional<PaymentTransaction> findByOrderIdForUpdate(@Param("orderId") Long orderId);
    @Query("select p from PaymentTransaction p where p.nextCheckAt <= :now order by p.nextCheckAt asc")
    List<PaymentTransaction> findDue(@Param("now") LocalDateTime now, Pageable page);
}

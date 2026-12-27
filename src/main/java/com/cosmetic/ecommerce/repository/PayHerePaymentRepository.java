package com.cosmetic.ecommerce.repository;

import com.cosmetic.ecommerce.entity.PayHerePayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PayHerePaymentRepository extends JpaRepository<PayHerePayment, Long> {
    Optional<PayHerePayment> findByOrderId(Long orderId);

    Optional<PayHerePayment> findByMerchantOrderId(String merchantOrderId);

    @Query("SELECT p.orderId FROM PayHerePayment p WHERE p.merchantOrderId = :merchantOrderId")
    Optional<Long> findOrderIdByMerchantOrderId(@Param("merchantOrderId") String merchantOrderId);

    Optional<PayHerePayment> findByPayherePaymentId(String payherePaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PayHerePayment p WHERE p.orderId = :orderId")
    Optional<PayHerePayment> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PayHerePayment p WHERE p.merchantOrderId = :merchantOrderId")
    Optional<PayHerePayment> findByMerchantOrderIdForUpdate(@Param("merchantOrderId") String merchantOrderId);
}

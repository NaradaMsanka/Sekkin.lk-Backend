package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.dto.AdminOrderDTO;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PayzyAdminOrderMappingTest {
    @Test void adminReceivesMatchingReferencesAmountsAndVerificationEvidence() {
        Order order = new Order();
        order.setId(123L);
        order.setPaymentMethod("PAYZY");
        order.setPaymentStatus("PAID");
        order.setTotalAmount(6400.0);
        order.setDeliveryCharge(400.0);
        PaymentTransaction payment = new PaymentTransaction();
        payment.setOrderId(123L);
        payment.setPaymentReference("attempt-123");
        payment.setExpectedAmount(new BigDecimal("6400.00"));
        payment.setPaymentStatus("PAID");
        payment.setVerificationSource("PROVIDER_STATUS_API");
        payment.setVerificationResult("AUTHENTICATED_SUCCESS");
        LocalDateTime verifiedAt = LocalDateTime.of(2026, 12, 10, 12, 0);
        payment.setVerifiedAt(verifiedAt);

        AdminOrderDTO result = AdminOrderDTO.from(order, payment);
        assertEquals(123L, result.id());
        assertEquals("attempt-123", result.paymentReference());
        assertEquals(new BigDecimal("6000.00"), result.paymentProductSubtotal());
        assertEquals(400.0, result.deliveryCharge());
        assertEquals(new BigDecimal("6400.00"), result.paymentExpectedAmount());
        assertEquals("PAID", result.paymentStatus());
        assertEquals("PROVIDER_STATUS_API", result.paymentVerificationSource());
        assertEquals("AUTHENTICATED_SUCCESS", result.paymentVerificationResult());
        assertEquals(verifiedAt, result.paymentVerifiedAt());
    }

    @Test void couponDiscountIsAddedBackOnlyForProductSubtotalDisplay() {
        Order order = new Order();
        order.setTotalAmount(5800.0);
        order.setDeliveryCharge(400.0);
        order.setCouponDiscount(600.0);
        PaymentTransaction payment = new PaymentTransaction();
        payment.setExpectedAmount(new BigDecimal("5800.00"));
        AdminOrderDTO result = AdminOrderDTO.from(order, payment);
        assertEquals(new BigDecimal("6000.00"), result.paymentProductSubtotal());
        assertEquals(new BigDecimal("5800.00"), result.paymentExpectedAmount());
    }

    @Test void adminUsesPaymentAttemptStateWhenOrderSummaryIsStale() {
        Order order = new Order();
        order.setPaymentMethod("PAYZY");
        order.setPaymentStatus("PAID");
        PaymentTransaction payment = new PaymentTransaction();
        payment.setPaymentStatus("PENDING");
        assertEquals("PENDING", AdminOrderDTO.from(order, payment).paymentStatus());
    }

    @Test void adminCanSeeProviderReportedAmountEvenWhenPaymentNeedsReview() {
        Order order = new Order(); order.setPaymentMethod("PAYZY"); order.setTotalAmount(14000.0);
        order.setDeliveryCharge(400.0);
        PaymentTransaction payment = new PaymentTransaction(); payment.setPaymentStatus("REVIEW");
        com.cosmetic.ecommerce.entity.PaymentObservation observed = new com.cosmetic.ecommerce.entity.PaymentObservation();
        observed.setProviderReference("PZY-mismatch"); observed.setReportedAmount(new BigDecimal("13600.00"));
        AdminOrderDTO dto = AdminOrderDTO.from(order, payment, java.util.List.of(observed));
        assertEquals("REVIEW", dto.paymentStatus());
        assertEquals("PZY-mismatch", dto.payzyObservations().getFirst().providerReference());
        assertEquals(new BigDecimal("13600.00"), dto.payzyObservations().getFirst().reportedAmount());
    }
}

package com.cosmetic.ecommerce.dto;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record AdminOrderDTO(Long id, String customerName, String customerEmail, String customerPhone,
        String shippingAddress, Double totalAmount, Double deliveryCharge, String status,
        String paymentMethod, String paymentStatus, LocalDateTime orderDate, Boolean inventoryReserved,
        LocalDateTime acceptedAt, String acceptedBy, String acceptanceReference,
        LocalDateTime codCollectedAt, String codCollectedBy, String codCollectionReference,
        String couponCode, java.math.BigDecimal couponPercentage, Double couponDiscount,
        String paymentReference, BigDecimal paymentExpectedAmount, String paymentCurrency,
        String providerTransactionId, LocalDateTime paymentCreatedAt, LocalDateTime paymentVerifiedAt,
        BigDecimal paymentProductSubtotal, String paymentVerificationSource, String paymentVerificationResult,
        java.util.List<String> payzyOrderNumbers, BigDecimal paymentReportedAmount,
        LocalDateTime paymentLastCheckedAt, String paymentVerificationIssue, String paymentTestMode,
        String paymentCheckoutState, java.util.List<PayzyObservationDTO> payzyObservations,
        Boolean paymentCartCheckout, LocalDateTime paymentCartClearedAt,
        Double bankTransferDiscount, LocalDateTime bankTransferVerifiedAt, String bankTransferReference) {
    public record PayzyObservationDTO(String providerReference, BigDecimal reportedAmount,
                                      OffsetDateTime providerCreatedAt, LocalDateTime observedAt) {}
    public static AdminOrderDTO from(Order order) {
        return from(order, null);
    }
    public static AdminOrderDTO from(Order order, PaymentTransaction payment) {
        return from(order, payment, java.util.List.of());
    }
    public static AdminOrderDTO from(Order order, PaymentTransaction payment,
                                     java.util.List<com.cosmetic.ecommerce.entity.PaymentObservation> observations) {
        return new AdminOrderDTO(order.getId(), order.getCustomerName(),
                order.getCustomerEmail() != null ? order.getCustomerEmail() : order.getUser() == null ? null : order.getUser().getEmail(),
                order.getCustomerPhone(), order.getShippingAddress(), order.getTotalAmount(), order.getDeliveryCharge(),
                order.getStatus(), order.getPaymentMethod(),
                payment != null && "PAYZY".equals(order.getPaymentMethod()) ? payment.getPaymentStatus() : order.getPaymentStatus(),
                order.getOrderDate(), order.getInventoryReserved(),
                order.getAcceptedAt(), order.getAcceptedBy(), order.getAcceptanceReference(),
                order.getCodCollectedAt(), order.getCodCollectedBy(), order.getCodCollectionReference(),
                order.getCouponCode(), order.getCouponPercentage(), order.getCouponDiscount(),
                payment == null ? null : payment.getPaymentReference(),
                payment == null ? null : payment.getExpectedAmount(),
                payment == null ? null : payment.getCurrency(),
                payment == null ? null : payment.getProviderTransactionId(),
                payment == null ? null : payment.getCreatedAt(),
                payment == null ? null : payment.getVerifiedAt(),
                payment == null ? null : productSubtotal(order),
                payment == null ? null : payment.getVerificationSource(),
                payment == null ? null : payment.getVerificationResult(),
                observations.stream().map(com.cosmetic.ecommerce.entity.PaymentObservation::getProviderReference).toList(),
                payment == null ? null : payment.getReportedAmount(),
                payment == null ? null : payment.getLastCheckedAt(),
                payment == null ? null : payment.getVerificationIssue(),
                payment == null ? null : payment.getTestMode(),
                payment == null ? null : payment.getCheckoutState(),
                observations.stream().map(o -> new PayzyObservationDTO(o.getProviderReference(),
                        o.getReportedAmount(), o.getProviderCreatedAt(), o.getObservedAt())).toList(),
                payment == null ? null : payment.isCartCheckout(),
                payment == null ? null : payment.getCartClearedAt(),
                order.getBankTransferDiscount(), order.getBankTransferVerifiedAt(), order.getBankTransferReference());
    }

    public static AdminOrderDTO fromPayHere(Order order, PayHerePayment payhere) {
        if (payhere == null) return from(order);
        String verificationResult = "PAID".equals(payhere.getPaymentStatus()) ? "AUTHENTICATED_SUCCESS"
                : "REVIEW".equals(payhere.getPaymentStatus()) ? "REQUIRES_REVIEW"
                : payhere.getPaymentStatus();
        return new AdminOrderDTO(order.getId(), order.getCustomerName(),
                order.getCustomerEmail() != null ? order.getCustomerEmail() : order.getUser() == null ? null : order.getUser().getEmail(),
                order.getCustomerPhone(), order.getShippingAddress(), order.getTotalAmount(), order.getDeliveryCharge(),
                order.getStatus(), order.getPaymentMethod(), payhere.getPaymentStatus(),
                order.getOrderDate(), order.getInventoryReserved(),
                order.getAcceptedAt(), order.getAcceptedBy(), order.getAcceptanceReference(),
                order.getCodCollectedAt(), order.getCodCollectedBy(), order.getCodCollectionReference(),
                order.getCouponCode(), order.getCouponPercentage(), order.getCouponDiscount(),
                payhere.getMerchantOrderId(), payhere.getExpectedAmount(), payhere.getCurrency(),
                payhere.getPayherePaymentId(), payhere.getCreatedAt(), payhere.getVerifiedAt(),
                productSubtotal(order),
                payhere.getLastNotifiedAt() == null ? null : "PAYHERE_WEBHOOK",
                verificationResult,
                payhere.getPayherePaymentId() == null ? java.util.List.of() : java.util.List.of(payhere.getPayherePaymentId()),
                payhere.getReportedAmount(),
                payhere.getLastNotifiedAt(),
                payhere.getVerificationIssue(),
                payhere.isSandbox() ? "on" : "off",
                payhere.getPayhereMethod() != null ? payhere.getPayhereMethod() : "READY",
                java.util.List.of(),
                payhere.isCartCheckout(),
                payhere.getCartClearedAt(),
                order.getBankTransferDiscount(), order.getBankTransferVerifiedAt(), order.getBankTransferReference());
    }

    private static BigDecimal productSubtotal(Order order) {
        if (order.getTotalAmount() == null || order.getDeliveryCharge() == null) return null;
        BigDecimal amount = BigDecimal.valueOf(order.getTotalAmount())
                .subtract(BigDecimal.valueOf(order.getDeliveryCharge()));
        if (order.getCouponDiscount() != null) amount = amount.add(BigDecimal.valueOf(order.getCouponDiscount()));
        return amount.setScale(2, java.math.RoundingMode.HALF_UP);
    }
}

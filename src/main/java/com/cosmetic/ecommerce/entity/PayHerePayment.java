package com.cosmetic.ecommerce.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Durable PayHere Checkout API payment attempt, updated only by verified server webhooks. */
@Entity
@Table(name = "payhere_payments", uniqueConstraints = {
        @UniqueConstraint(name = "uk_payhere_payments_order", columnNames = "order_id"),
        @UniqueConstraint(name = "uk_payhere_payments_merchant_order", columnNames = "merchant_order_id"),
        @UniqueConstraint(name = "uk_payhere_payments_provider_id", columnNames = "payhere_payment_id")
})
public class PayHerePayment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "merchant_order_id", nullable = false, length = 100)
    private String merchantOrderId;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(name = "sandbox", nullable = false)
    private boolean sandbox = true;

    @Column(name = "expected_amount", nullable = false, precision = 17, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency = "LKR";

    @Column(name = "payment_status", nullable = false, length = 32)
    private String paymentStatus = "PENDING";

    @Column(name = "payhere_payment_id", length = 160)
    private String payherePaymentId;

    @Column(name = "payhere_status_code")
    private Integer payhereStatusCode;

    @Column(name = "payhere_method", length = 64)
    private String payhereMethod;

    @Column(name = "payhere_status_message", length = 255)
    private String payhereStatusMessage;

    @Column(name = "reported_amount", precision = 17, scale = 2)
    private BigDecimal reportedAmount;

    @Column(name = "reported_currency", length = 16)
    private String reportedCurrency;

    @Column(name = "cart_checkout", nullable = false)
    private boolean cartCheckout;

    @Column(name = "cart_cleared_at")
    private LocalDateTime cartClearedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "last_notified_at")
    private LocalDateTime lastNotifiedAt;

    @Column(name = "verification_issue", length = 100)
    private String verificationIssue;

    @PreUpdate
    private void touch() {
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long value) { orderId = value; }
    public String getMerchantOrderId() { return merchantOrderId; }
    public void setMerchantOrderId(String value) { merchantOrderId = value; }
    public String getMerchantId() { return merchantId; }
    public void setMerchantId(String value) { merchantId = value; }
    public boolean isSandbox() { return sandbox; }
    public void setSandbox(boolean value) { sandbox = value; }
    public BigDecimal getExpectedAmount() { return expectedAmount; }
    public void setExpectedAmount(BigDecimal value) { expectedAmount = value; }
    public String getCurrency() { return currency; }
    public void setCurrency(String value) { currency = value; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String value) { paymentStatus = value; }
    public String getPayherePaymentId() { return payherePaymentId; }
    public void setPayherePaymentId(String value) { payherePaymentId = value; }
    public Integer getPayhereStatusCode() { return payhereStatusCode; }
    public void setPayhereStatusCode(Integer value) { payhereStatusCode = value; }
    public String getPayhereMethod() { return payhereMethod; }
    public void setPayhereMethod(String value) { payhereMethod = value; }
    public String getPayhereStatusMessage() { return payhereStatusMessage; }
    public void setPayhereStatusMessage(String value) { payhereStatusMessage = value; }
    public BigDecimal getReportedAmount() { return reportedAmount; }
    public void setReportedAmount(BigDecimal value) { reportedAmount = value; }
    public String getReportedCurrency() { return reportedCurrency; }
    public void setReportedCurrency(String value) { reportedCurrency = value; }
    public boolean isCartCheckout() { return cartCheckout; }
    public void setCartCheckout(boolean value) { cartCheckout = value; }
    public LocalDateTime getCartClearedAt() { return cartClearedAt; }
    public void setCartClearedAt(LocalDateTime value) { cartClearedAt = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(LocalDateTime value) { verifiedAt = value; }
    public LocalDateTime getLastNotifiedAt() { return lastNotifiedAt; }
    public void setLastNotifiedAt(LocalDateTime value) { lastNotifiedAt = value; }
    public String getVerificationIssue() { return verificationIssue; }
    public void setVerificationIssue(String value) { verificationIssue = value; }
}

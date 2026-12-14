package com.cosmetic.ecommerce.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** A distinct payment record; order fulfillment remains on Order. */
@Entity
@Table(name = "payment_transactions", uniqueConstraints = {
        @UniqueConstraint(name = "uk_payment_transactions_order", columnNames = "order_id"),
        @UniqueConstraint(name = "uk_payment_transactions_reference", columnNames = "payment_reference"),
        @UniqueConstraint(name = "uk_payment_transactions_provider_id", columnNames = "provider_transaction_id")
})
public class PaymentTransaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "order_id", nullable = false) private Long orderId;
    @Column(name = "payment_reference", nullable = false, length = 100) private String paymentReference;
    @Column(nullable = false, length = 16) private String provider = "PAYZY";
    @Column(name = "provider_transaction_id", length = 160) private String providerTransactionId;
    @Column(name = "payment_method", nullable = false, length = 16) private String paymentMethod = "PAYZY";
    @Column(name = "expected_amount", nullable = false, precision = 17, scale = 2) private BigDecimal expectedAmount;
    @Column(nullable = false, length = 3) private String currency = "LKR";
    @Column(name = "payment_status", nullable = false, length = 32) private String paymentStatus = "PENDING";
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    @Column(name = "verified_at") private LocalDateTime verifiedAt;
    @Column(name = "verification_source", length = 32) private String verificationSource;
    @Column(name = "verification_result", length = 40) private String verificationResult;
    @Column(name = "x_amount", precision = 17, scale = 2) private BigDecimal xAmount;
    @Column(name = "x_freight", precision = 17, scale = 2) private BigDecimal xFreight;
    @Column(name = "shop_id", length = 32) private String shopId;
    @Column(name = "test_mode", length = 3) private String testMode;
    @Column(name = "signed_fields_json", columnDefinition = "text") private String signedFieldsJson;
    @Column(name = "signed_canonical", columnDefinition = "text") private String signedCanonical;
    @Column(name = "request_signature", length = 100) private String requestSignature;
    @Column(name = "checkout_state", length = 32) private String checkoutState = "INITIATING";
    @Column(name = "checkout_url", columnDefinition = "text") private String checkoutUrl;
    @Column(name = "cart_checkout", nullable = false) private boolean cartCheckout;
    @Column(name = "cart_cleared_at") private LocalDateTime cartClearedAt;
    @Column(name = "last_checked_at") private LocalDateTime lastCheckedAt;
    @Column(name = "next_check_at") private LocalDateTime nextCheckAt;
    @Column(name = "check_count", nullable = false) private int checkCount;
    @Column(name = "verification_issue", length = 100) private String verificationIssue;
    @Column(name = "reported_amount", precision = 17, scale = 2) private BigDecimal reportedAmount;
    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, orphanRemoval = true)
    private java.util.List<PaymentObservation> observations = new java.util.ArrayList<>();

    @PreUpdate private void touch() { updatedAt = LocalDateTime.now(ZoneOffset.UTC); }
    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long value) { orderId = value; }
    public String getPaymentReference() { return paymentReference; }
    public void setPaymentReference(String value) { paymentReference = value; }
    public String getProvider() { return provider; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public void setProviderTransactionId(String value) { providerTransactionId = value; }
    public String getPaymentMethod() { return paymentMethod; }
    public BigDecimal getExpectedAmount() { return expectedAmount; }
    public void setExpectedAmount(BigDecimal value) { expectedAmount = value; }
    public String getCurrency() { return currency; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String value) { paymentStatus = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(LocalDateTime value) { verifiedAt = value; }
    public String getVerificationSource() { return verificationSource; }
    public void setVerificationSource(String value) { verificationSource = value; }
    public String getVerificationResult() { return verificationResult; }
    public void setVerificationResult(String value) { verificationResult = value; }
    public BigDecimal getXAmount() { return xAmount; }
    public void setXAmount(BigDecimal value) { xAmount = value; }
    public BigDecimal getXFreight() { return xFreight; }
    public void setXFreight(BigDecimal value) { xFreight = value; }
    public String getShopId() { return shopId; }
    public void setShopId(String value) { shopId = value; }
    public String getTestMode() { return testMode; }
    public void setTestMode(String value) { testMode = value; }
    public String getSignedFieldsJson() { return signedFieldsJson; }
    public void setSignedFieldsJson(String value) { signedFieldsJson = value; }
    public String getSignedCanonical() { return signedCanonical; }
    public void setSignedCanonical(String value) { signedCanonical = value; }
    public String getRequestSignature() { return requestSignature; }
    public void setRequestSignature(String value) { requestSignature = value; }
    public String getCheckoutState() { return checkoutState; }
    public void setCheckoutState(String value) { checkoutState = value; }
    public String getCheckoutUrl() { return checkoutUrl; }
    public void setCheckoutUrl(String value) { checkoutUrl = value; }
    public boolean isCartCheckout() { return cartCheckout; }
    public void setCartCheckout(boolean value) { cartCheckout = value; }
    public LocalDateTime getCartClearedAt() { return cartClearedAt; }
    public void setCartClearedAt(LocalDateTime value) { cartClearedAt = value; }
    public LocalDateTime getLastCheckedAt() { return lastCheckedAt; }
    public void setLastCheckedAt(LocalDateTime value) { lastCheckedAt = value; }
    public LocalDateTime getNextCheckAt() { return nextCheckAt; }
    public void setNextCheckAt(LocalDateTime value) { nextCheckAt = value; }
    public int getCheckCount() { return checkCount; }
    public void setCheckCount(int value) { checkCount = value; }
    public String getVerificationIssue() { return verificationIssue; }
    public void setVerificationIssue(String value) { verificationIssue = value; }
    public BigDecimal getReportedAmount() { return reportedAmount; }
    public void setReportedAmount(BigDecimal value) { reportedAmount = value; }
    public java.util.List<PaymentObservation> getObservations() { return observations; }
}

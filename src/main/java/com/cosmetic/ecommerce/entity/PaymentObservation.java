package com.cosmetic.ecommerce.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** One provider-reported successful attempt, retained even if it needs manual review. */
@Entity
@Table(name = "payment_observations", uniqueConstraints =
        @UniqueConstraint(name = "uk_payment_observations_provider_reference", columnNames = "provider_reference"))
public class PaymentObservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false) private PaymentTransaction payment;
    @Column(name = "provider_reference", nullable = false, length = 160) private String providerReference;
    @Column(name = "reported_amount", nullable = false, precision = 17, scale = 2) private BigDecimal reportedAmount;
    @Column(name = "provider_created_at") private OffsetDateTime providerCreatedAt;
    @Column(name = "observed_at", nullable = false) private java.time.LocalDateTime observedAt = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
    @Column(name = "issue", length = 100) private String issue;
    public Long getId() { return id; }
    public PaymentTransaction getPayment() { return payment; }
    public void setPayment(PaymentTransaction value) { payment = value; }
    public String getProviderReference() { return providerReference; }
    public void setProviderReference(String value) { providerReference = value; }
    public BigDecimal getReportedAmount() { return reportedAmount; }
    public void setReportedAmount(BigDecimal value) { reportedAmount = value; }
    public OffsetDateTime getProviderCreatedAt() { return providerCreatedAt; }
    public void setProviderCreatedAt(OffsetDateTime value) { providerCreatedAt = value; }
    public java.time.LocalDateTime getObservedAt() { return observedAt; }
    public String getIssue() { return issue; }
    public void setIssue(String value) { issue = value; }
}

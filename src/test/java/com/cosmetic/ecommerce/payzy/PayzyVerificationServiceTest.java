package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.PaymentObservation;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.entity.Product;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PaymentObservationRepository;
import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import com.cosmetic.ecommerce.service.CartService;
import com.cosmetic.ecommerce.service.OrderPlacementService;
import com.cosmetic.ecommerce.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Mocked provider evidence through the real transition logic; no Payzy network calls. */
class PayzyVerificationServiceTest {
    private final PayzyProperties properties = mock(PayzyProperties.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
    private final PaymentObservationRepository observations = mock(PaymentObservationRepository.class);
    private final PayzyGatewayClient gateway = mock(PayzyGatewayClient.class);
    private final CartService carts = mock(CartService.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final Order order = new Order();
    private final PaymentTransaction attempt = new PaymentTransaction();
    private PayzyPaymentService service;

    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        when(properties.getStatusAmountBasis()).thenReturn("CUSTOMER_TOTAL");
        order.setId(17L); order.setPaymentMethod("PAYZY"); order.setPaymentStatus("PENDING");
        order.setStatus("PENDING"); order.setInventoryReserved(true);
        order.setTotalAmount(14000.0); order.setDeliveryCharge(400.0); order.setCouponDiscount(0.0);
        OrderItem item = new OrderItem(); item.setOrder(order); item.setPrice(13600.0); item.setQuantity(1);
        order.getOrderItems().add(item);
        ReflectionTestUtils.setField(attempt, "id", 11L);
        attempt.setOrderId(17L); attempt.setPaymentReference("SK-test-reference");
        attempt.setExpectedAmount(new BigDecimal("14000.00"));
        attempt.setXAmount(new BigDecimal("14000.00")); attempt.setXFreight(new BigDecimal("400.00"));
        attempt.setTestMode("off");
        when(payments.findByOrderIdForUpdate(17L)).thenReturn(Optional.of(attempt));
        when(payments.findByOrderId(17L)).thenReturn(Optional.of(attempt));
        when(orders.findByIdForUpdate(17L)).thenReturn(Optional.of(order));
        when(observations.findByProviderReference(any())).thenReturn(Optional.empty());
        service = new PayzyPaymentService(properties, mock(OrderService.class), mock(OrderPlacementService.class),
                payments, observations, orders, carts, mock(PayzyCheckoutAdapter.class), gateway, manager);
    }

    private PayzyGatewayClient.StatusRecord paid(String providerReference, String amount) {
        return new PayzyGatewayClient.StatusRecord(true, providerReference, new BigDecimal(amount), null);
    }
    private PayzyGatewayClient.StatusRecord falseRecord() {
        return new PayzyGatewayClient.StatusRecord(false, null, null, null);
    }

    @Test void falseAttemptsBeforeAndAfterOneTrueStillVerifyExactCustomerTotal() {
        when(gateway.lookup("SK-test-reference", "off"))
                .thenReturn(List.of(falseRecord(), paid("PZY-1", "14000.00"), falseRecord()));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals("PZY-1", attempt.getProviderTransactionId());
        assertEquals("STATUS_API", attempt.getVerificationSource());
        assertEquals("AUTHENTICATED_SUCCESS", attempt.getVerificationResult());
        assertNotNull(attempt.getVerifiedAt());
        verify(observations).save(any(PaymentObservation.class));
        assertFalse(service.verifyOrder(17L, false)); // persisted rate limit prevents a second call
        verify(gateway, times(1)).lookup(any(), any());
    }

    @Test void allFalseAndEmptyArraysRemainPendingAndDoNotMeanPermanentFailure() {
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(falseRecord(), falseRecord()));
        service.verifyOrder(17L, false);
        assertEquals("PENDING", attempt.getPaymentStatus());
        assertEquals("PENDING", order.getPaymentStatus());
        assertNull(attempt.getVerifiedAt());
        verify(observations, never()).save(any());
    }

    @Test void wrongAmountAndCrossOrderProviderReferenceRequireReview() {
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-1", "13600.00")));
        service.verifyOrder(17L, false);
        assertEquals("REVIEW", attempt.getPaymentStatus());
        assertEquals("AMOUNT_MISMATCH", attempt.getVerificationIssue());
        assertNull(attempt.getVerifiedAt());

        attempt.setLastCheckedAt(null); attempt.setPaymentStatus("PENDING"); order.setPaymentStatus("PENDING");
        PaymentTransaction another = new PaymentTransaction(); ReflectionTestUtils.setField(another, "id", 99L);
        PaymentObservation previous = new PaymentObservation(); previous.setPayment(another);
        previous.setProviderReference("PZY-2"); previous.setReportedAmount(new BigDecimal("14000.00"));
        when(observations.findByProviderReference("PZY-2")).thenReturn(Optional.of(previous));
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-2", "14000.00")));
        service.verifyOrder(17L, false);
        assertEquals("REVIEW", attempt.getPaymentStatus());
        assertEquals("CROSS_ORDER_PROVIDER_REFERENCE", attempt.getVerificationIssue());
    }

    @Test void twoDistinctSuccessesAreRecordedAndFulfilledOnce() {
        when(gateway.lookup("SK-test-reference", "off"))
                .thenReturn(List.of(paid("PZY-1", "14000.00"), paid("PZY-2", "14000.00")));
        service.verifyOrder(17L, false);
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("MULTIPLE_SUCCESSES", attempt.getVerificationIssue());
        verify(observations, times(2)).save(any(PaymentObservation.class));
    }

    @Test void repeatedIdenticalRecordDoesNotCreateASecondChargeObservation() {
        when(gateway.lookup("SK-test-reference", "off"))
                .thenReturn(List.of(paid("PZY-1", "14000.00"), paid("PZY-1", "14000.00")));
        service.verifyOrder(17L, false);
        assertEquals("PAID", attempt.getPaymentStatus());
        assertNull(attempt.getVerificationIssue());
        verify(observations, times(1)).save(any(PaymentObservation.class));
    }

    @Test void lateOrTestPaymentIsObservedButNeverAuthorizesFulfillment() {
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-1", "14000.00")));
        order.setStatus("CANCELLED"); order.setInventoryReserved(false);
        service.verifyOrder(17L, false);
        assertEquals("REVIEW", attempt.getPaymentStatus());
        assertEquals("LATE_PAYMENT_AFTER_CANCELLATION", attempt.getVerificationIssue());
        assertNull(attempt.getVerifiedAt());

        attempt.setLastCheckedAt(null); attempt.setPaymentStatus("PENDING"); order.setPaymentStatus("PENDING");
        order.setStatus("PENDING"); order.setInventoryReserved(false); attempt.setTestMode("on");
        when(gateway.lookup("SK-test-reference", "on")).thenReturn(List.of(paid("PZY-1", "14000.00")));
        service.verifyOrder(17L, false);
        assertEquals("REVIEW", attempt.getPaymentStatus());
        assertEquals("TEST_PAYMENT_NO_FULFILLMENT", attempt.getVerificationIssue());
        assertNull(attempt.getVerifiedAt());
    }

    @Test void verifiedPaidCannotBeDowngradedByLaterNetworkErrorOrFalseRecord() {
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-1", "14000.00")));
        service.verifyOrder(17L, false);
        attempt.setLastCheckedAt(null);
        when(gateway.lookup("SK-test-reference", "off")).thenThrow(new PayzyGatewayClient.GatewayException("timeout"));
        service.verifyOrder(17L, false);
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("AUTHENTICATED_SUCCESS", attempt.getVerificationResult());
        assertEquals("STATUS_UNAVAILABLE_AFTER_PAID", attempt.getVerificationIssue());

        attempt.setLastCheckedAt(null);
        doReturn(List.of(falseRecord())).when(gateway).lookup("SK-test-reference", "off");
        service.verifyOrder(17L, false);
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("AUTHENTICATED_SUCCESS", attempt.getVerificationResult());
        assertEquals("PREVIOUSLY_PAID_STATUS_MISSING", attempt.getVerificationIssue());
    }

    @Test void cartFailureCannotUndoPaidAndCleanupRetriesExactlyOnce() {
        attempt.setCartCheckout(true);
        User buyer = new User(); buyer.setEmail("buyer@example.test"); order.setUser(buyer);
        Product product = new Product(); product.setId(5L); order.getOrderItems().getFirst().setProduct(product);
        doThrow(new IllegalStateException("cart unavailable")).doNothing().when(carts)
                .removePurchasedQuantities(eq("buyer@example.test"), anyMap());
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-1", "14000.00")));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("AUTHENTICATED_SUCCESS", attempt.getVerificationResult());
        assertEquals("CART_CLEANUP_FAILED", attempt.getVerificationIssue());
        assertNull(attempt.getCartClearedAt());
        assertFalse(service.verifyOrder(17L, false)); // status lookup is rate limited, cleanup is retryable
        assertNotNull(attempt.getCartClearedAt());
        assertNull(attempt.getVerificationIssue());
        assertFalse(service.verifyOrder(17L, false));
        verify(carts, times(2)).removePurchasedQuantities(eq("buyer@example.test"), anyMap());
    }

    @Test void legacyMerchandiseXAmountSnapshotStillRejectsUnderchargedPaymentAsAmountMismatch() {
        attempt.setXAmount(new BigDecimal("13600.00"));
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-OLD", "13600.00")));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("REVIEW", attempt.getPaymentStatus());
        assertEquals("AMOUNT_MISMATCH", attempt.getVerificationIssue());
        assertNull(attempt.getVerifiedAt());
    }

    @Test void unpaidAttemptCanReverifyAfterShortReturnCooldown() {
        when(gateway.lookup("SK-test-reference", "off"))
                .thenReturn(List.of())
                .thenReturn(List.of(paid("PZY-DELAYED", "14000.00")));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("PENDING", attempt.getPaymentStatus());
        assertFalse(service.verifyOrder(17L, false));
        attempt.setLastCheckedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(6));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("PZY-DELAYED", attempt.getProviderTransactionId());
    }

    @Test void futureSkewedLastCheckedAtDoesNotBlockVerification() {
        attempt.setLastCheckedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(5).plusMinutes(30));
        when(gateway.lookup("SK-test-reference", "off")).thenReturn(List.of(paid("PZY-SKEW", "14000.00")));
        assertTrue(service.verifyOrder(17L, false));
        assertEquals("PAID", attempt.getPaymentStatus());
        assertEquals("PZY-SKEW", attempt.getProviderTransactionId());
    }
}

package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import com.cosmetic.ecommerce.entity.Product;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PayHerePaymentRepository;
import com.cosmetic.ecommerce.service.CartService;
import com.cosmetic.ecommerce.service.OrderPlacementService;
import com.cosmetic.ecommerce.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PayHerePaymentServiceTest {
    private static final String MERCHANT_ID = "1211149";
    private static final String SECRET = "synthetic-payhere-secret";
    private static final String REF = "SKPH-order-99";

    private PayHereProperties properties;
    private OrderRepository orders;
    private OrderService orderService;
    private OrderPlacementService placement;
    private PayHerePaymentRepository payments;
    private CartService carts;
    private PayHerePaymentService service;
    private Order order;
    private PayHerePayment payment;

    @BeforeEach void setup() {
        properties = new PayHereProperties();
        ReflectionTestUtils.setField(properties, "enabled", true);
        ReflectionTestUtils.setField(properties, "checkoutEnabled", true);
        ReflectionTestUtils.setField(properties, "sandbox", false);
        ReflectionTestUtils.setField(properties, "merchantId", MERCHANT_ID);
        ReflectionTestUtils.setField(properties, "merchantSecret", SECRET);
        ReflectionTestUtils.setField(properties, "notifyUrl", "https://api.sekkin.lk/api/payments/payhere/notify");
        ReflectionTestUtils.setField(properties, "returnUrl", "https://www.sekkin.lk/payment/payhere/return");
        ReflectionTestUtils.setField(properties, "cancelUrl", "https://www.sekkin.lk/payment/payhere/cancel");

        orders = mock(OrderRepository.class);
        payments = mock(PayHerePaymentRepository.class);
        carts = mock(CartService.class);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());

        order = new Order();
        order.setId(99L);
        order.setStatus("PENDING");
        order.setPaymentMethod("PAYHERE");
        order.setPaymentStatus("PENDING");
        order.setInventoryReserved(true);
        order.setTotalAmount(2900.0);
        order.setDeliveryCharge(400.0);
        User buyer = new User();
        buyer.setEmail("buyer@example.test");
        order.setUser(buyer);
        Product product = new Product();
        product.setId(7L);
        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setProduct(product);
        item.setQuantity(1);
        item.setPrice(2500.0);
        order.getOrderItems().add(item);

        payment = new PayHerePayment();
        ReflectionTestUtils.setField(payment, "id", 15L);
        payment.setOrderId(99L);
        payment.setMerchantOrderId(REF);
        payment.setMerchantId(MERCHANT_ID);
        payment.setSandbox(false);
        payment.setExpectedAmount(new BigDecimal("2900.00"));
        payment.setCurrency("LKR");
        payment.setPaymentStatus("PENDING");
        payment.setCartCheckout(true);

        when(payments.findByMerchantOrderIdForUpdate(REF)).thenReturn(Optional.of(payment));
        when(payments.findByOrderId(99L)).thenReturn(Optional.of(payment));
        when(payments.findByOrderIdForUpdate(99L)).thenReturn(Optional.of(payment));
        when(payments.findByPayherePaymentId(any())).thenReturn(Optional.empty());
        when(orders.findByIdForUpdate(99L)).thenReturn(Optional.of(order));

        orderService = mock(OrderService.class);
        placement = mock(OrderPlacementService.class);
        when(orderService.getOrderById(99L, "buyer@example.test")).thenReturn(order);
        service = new PayHerePaymentService(properties, orderService, placement,
                payments, orders, carts, new PayHereCheckoutAdapter(), manager);
    }

    private Map<String, String> signedWebhook(String amount, String currency, String statusCode, String paymentId) {
        String sig = PayHereSignatureService.notificationSignature(MERCHANT_ID, REF, amount, currency, statusCode, SECRET);
        Map<String, String> params = new HashMap<>();
        params.put("merchant_id", MERCHANT_ID);
        params.put("order_id", REF);
        params.put("payment_id", paymentId);
        params.put("payhere_amount", amount);
        params.put("payhere_currency", currency);
        params.put("status_code", statusCode);
        params.put("md5sig", sig);
        params.put("method", "VISA");
        params.put("status_message", "Successfully completed the payment.");
        return params;
    }

    @Test void verifiedLiveSuccessMarksOrderPaidAndClearsCartIdempotently() {
        Map<String, String> webhook = signedWebhook("2900.00", "LKR", "2", "32002501");
        service.handleNotification(webhook);

        assertEquals("PAID", payment.getPaymentStatus());
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals("32002501", payment.getPayherePaymentId());
        assertEquals("VISA", payment.getPayhereMethod());
        assertNotNull(payment.getVerifiedAt());
        assertNotNull(payment.getCartClearedAt());
        verify(carts, times(1)).removePurchasedQuantities(eq("buyer@example.test"), anyMap());

        // Duplicate webhook or late cancel/fail must not re-clear cart or downgrade PAID.
        service.handleNotification(webhook);
        service.handleNotification(signedWebhook("2900.00", "LKR", "-2", "32002501"));
        assertEquals("PAID", payment.getPaymentStatus());
        assertEquals("PAID", order.getPaymentStatus());
        verify(carts, times(1)).removePurchasedQuantities(eq("buyer@example.test"), anyMap());
    }

    @Test void sandboxSuccessIsVerifiedInReviewModeWithoutFulfillingLiveStock() {
        payment.setSandbox(true);
        order.setInventoryReserved(false);

        service.handleNotification(signedWebhook("2900.00", "LKR", "2", "32009999"));

        assertEquals("REVIEW", payment.getPaymentStatus());
        assertEquals("REVIEW", order.getPaymentStatus());
        assertEquals("SANDBOX_PAYMENT_NO_FULFILLMENT", payment.getVerificationIssue());
        assertEquals("32009999", payment.getPayherePaymentId());
        assertEquals(2, payment.getPayhereStatusCode());
        assertNull(payment.getVerifiedAt());
        verify(carts, never()).removePurchasedQuantities(any(), anyMap());
    }

    @Test void invalidSignatureRejectsWebhookWithoutTouchingDatabase() {
        Map<String, String> tampered = signedWebhook("2900.00", "LKR", "2", "32002501");
        tampered.put("md5sig", "00000000000000000000000000000000");

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.handleNotification(tampered));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals("PENDING", payment.getPaymentStatus());
        verifyNoInteractions(payments, orders, carts);
    }

    @Test void amountMismatchAndCrossOrderPaymentIdFlagManualReview() {
        service.handleNotification(signedWebhook("2500.00", "LKR", "2", "32002502"));
        assertEquals("REVIEW", payment.getPaymentStatus());
        assertEquals("AMOUNT_MISMATCH", payment.getVerificationIssue());
        assertNull(payment.getVerifiedAt());

        payment.setPaymentStatus("PENDING");
        order.setPaymentStatus("PENDING");
        payment.setVerificationIssue(null);
        PayHerePayment other = new PayHerePayment();
        ReflectionTestUtils.setField(other, "id", 88L);
        when(payments.findByPayherePaymentId("32002503")).thenReturn(Optional.of(other));

        service.handleNotification(signedWebhook("2900.00", "LKR", "2", "32002503"));
        assertEquals("REVIEW", payment.getPaymentStatus());
        assertEquals("CROSS_ORDER_PROVIDER_REFERENCE", payment.getVerificationIssue());
    }

    @Test void cancelFailedAndChargebackTransitionsWorkSafely() {
        service.handleNotification(signedWebhook("2900.00", "LKR", "-1", "32002504"));
        assertEquals("CANCELLED", payment.getPaymentStatus());
        assertEquals("CANCELLED", order.getPaymentStatus());

        payment.setPaymentStatus("PENDING");
        order.setPaymentStatus("PENDING");
        service.handleNotification(signedWebhook("2900.00", "LKR", "-2", "32002505"));
        assertEquals("FAILED", payment.getPaymentStatus());
        assertEquals("FAILED", order.getPaymentStatus());

        // Chargeback overrides even PAID.
        payment.setPaymentStatus("PAID");
        order.setPaymentStatus("PAID");
        service.handleNotification(signedWebhook("2900.00", "LKR", "-3", "32002506"));
        assertEquals("CHARGEDBACK", payment.getPaymentStatus());
        assertEquals("CHARGEDBACK", order.getPaymentStatus());
        assertEquals("CHARGEDBACK", payment.getVerificationIssue());
    }

    @Test void unnotifiedPendingRetryRefreshesMerchantIdAfterCredentialFix() {
        order.setCustomerName("Amaya Perera");
        order.setCustomerEmail("buyer@example.test");
        order.setCustomerPhone("0771234567");
        order.setShippingAddress("42 Galle Road, Colombo");
        payment.setMerchantId("1299999"); // stale merchant ID from earlier misconfiguration
        payment.setSandbox(true);
        ReflectionTestUtils.setField(properties, "sandbox", true);
        ReflectionTestUtils.setField(properties, "merchantId", MERCHANT_ID);

        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "buyer@example.test", "n/a", java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("USER")));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            when(placement.placeDirectPayHere(any(), any(), eq("buyer@example.test"), any())).thenReturn(order);
            var req = new com.cosmetic.ecommerce.dto.DirectOrderRequestDTO();
            req.setCity("Colombo");
            PayHerePaymentService.CheckoutStart start = service.checkoutDirect("idem-key-1", req, "buyer@example.test");
            assertEquals(MERCHANT_ID, payment.getMerchantId());
            assertEquals(MERCHANT_ID, start.fields().get("merchant_id"));
            assertEquals(PayHereSignatureService.checkoutHash(MERCHANT_ID, REF, new BigDecimal("2900.00"), "LKR", SECRET),
                    start.fields().get("hash"));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}

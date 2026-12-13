package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayzyReturnServiceTest {
    private static final String SIGNATURE = Base64.getEncoder().encodeToString(new byte[32]);
    private final PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final PayzyReturnService service = new PayzyReturnService(transactions, orders);
    private PaymentTransaction attempt;
    private Order order;

    @BeforeEach void setup() {
        attempt = new PaymentTransaction();
        attempt.setOrderId(123L);
        attempt.setPaymentReference("attempt-123");
        attempt.setExpectedAmount(new BigDecimal("6400.00"));
        order = new Order();
        order.setId(123L);
        order.setPaymentMethod("PAYZY");
        order.setPaymentStatus("PENDING");
        order.setTotalAmount(6400.0);
        order.setDeliveryCharge(400.0);
        OrderItem item = new OrderItem();
        item.setQuantity(1); item.setPrice(6000.0); item.setOrder(order);
        order.getOrderItems().add(item);
        when(transactions.findByPaymentReference("attempt-123")).thenReturn(Optional.of(attempt));
        when(orders.findById(123L)).thenReturn(Optional.of(order));
    }

    @Test void browserReturnAndReplayNeverAuthenticateOrChangePaymentState() {
        assertEquals(Optional.of(123L), service.locateOrder("attempt-123", "00", SIGNATURE));
        assertEquals(Optional.of(123L), service.locateOrder("attempt-123", "00", SIGNATURE));
        assertEquals("PENDING", attempt.getPaymentStatus());
        assertEquals("PENDING", order.getPaymentStatus());
        assertNull(attempt.getVerifiedAt());
        verify(transactions, never()).save(any());
        verify(orders, never()).save(any());
    }

    @Test void changedResponseCodeAndNonSuccessCannotBeMistakenForPaidOrFailed() {
        assertEquals(Optional.of(123L), service.locateOrder("attempt-123", "05", SIGNATURE));
        assertEquals(Optional.of(123L), service.locateOrder("attempt-123", "00", SIGNATURE));
        assertEquals("PENDING", attempt.getPaymentStatus());
        assertEquals("PENDING", order.getPaymentStatus());
    }

    @Test void wrongReferenceAmountOrPaymentMethodDoesNotResolveOrder() {
        assertTrue(service.locateOrder("unknown", "00", SIGNATURE).isEmpty());
        attempt.setExpectedAmount(new BigDecimal("6000.00"));
        assertTrue(service.locateOrder("attempt-123", "00", SIGNATURE).isEmpty());
        attempt.setExpectedAmount(new BigDecimal("6400.00"));
        order.setPaymentMethod("COD");
        assertTrue(service.locateOrder("attempt-123", "00", SIGNATURE).isEmpty());
        verify(orders, never()).save(any());
    }

    @Test void inconsistentStoredFreightOrTotalDoesNotResolveOrder() {
        order.setTotalAmount(6800.0);
        assertTrue(service.locateOrder("attempt-123", "00", SIGNATURE).isEmpty());
        order.setTotalAmount(6400.0);
        order.setDeliveryCharge(800.0);
        assertTrue(service.locateOrder("attempt-123", "00", SIGNATURE).isEmpty());
        verify(orders, never()).save(any());
    }

    @Test void missingOrMalformedParametersAreRejectedBeforeLookup() {
        for (String[] input : new String[][] {
                {null, "00", SIGNATURE}, {"attempt-123", null, SIGNATURE},
                {"attempt-123", "00", null}, {"attempt-123", "00", "invalid-signature"},
                {"attempt-123\n", "00", SIGNATURE}}) {
            ResponseStatusException error = assertThrows(ResponseStatusException.class,
                    () -> service.locateOrder(input[0], input[1], input[2]));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verifyNoInteractions(transactions, orders);
    }
}

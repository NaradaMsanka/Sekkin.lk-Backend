package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.Optional;

class PayzyPaymentServiceTest {
    @Test void featureFlagCannotInitiateWhileProviderVerificationIsUnspecified() {
        PayzyProperties properties = mock(PayzyProperties.class);
        when(properties.isEnabled()).thenReturn(true);
        OrderService orders = mock(OrderService.class);
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        PayzyPaymentService service = new PayzyPaymentService(properties, orders, transactions);
        assertFalse(service.isAvailable());
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.initiate(123L, "shopper@example.test"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
        verifyNoInteractions(orders, transactions);
    }

    @Test void statusChecksOrderOwnershipBeforeLookingUpPayment() {
        OrderService orders = mock(OrderService.class);
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        when(orders.getOrderById(123L, "other@example.test"))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));
        PayzyPaymentService service = new PayzyPaymentService(mock(PayzyProperties.class), orders, transactions);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.status(123L, "other@example.test")).getStatusCode());
        verifyNoInteractions(transactions);
    }

    @Test void pendingStatusCannotBeReportedAsPaidOrAppliedToCodOrder() {
        OrderService orders = mock(OrderService.class);
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        Order order = new Order(); order.setPaymentMethod("PAYZY");
        when(orders.getOrderById(123L, "buyer@example.test")).thenReturn(order);
        PaymentTransaction payment = new PaymentTransaction();
        payment.setOrderId(123L); payment.setPaymentReference("attempt-123");
        payment.setExpectedAmount(new BigDecimal("1400.00"));
        when(transactions.findByOrderId(123L)).thenReturn(Optional.of(payment));
        PayzyPaymentService service = new PayzyPaymentService(mock(PayzyProperties.class), orders, transactions);
        assertEquals("PENDING", service.status(123L, "buyer@example.test").paymentStatus());
        assertEquals("1400.00", service.status(123L, "buyer@example.test").expectedAmount());
        order.setPaymentMethod("COD");
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.status(123L, "buyer@example.test")).getStatusCode());
    }
}

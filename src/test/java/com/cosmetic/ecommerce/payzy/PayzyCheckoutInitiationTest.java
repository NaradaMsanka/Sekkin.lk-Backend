package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PaymentObservationRepository;
import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import com.cosmetic.ecommerce.service.CartService;
import com.cosmetic.ecommerce.service.OrderPlacementService;
import com.cosmetic.ecommerce.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayzyCheckoutInitiationTest {
    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test void uncertainProviderPostPreservesOneAttemptAndNeverPostsItAgain() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "buyer@example.test", null, List.of(new SimpleGrantedAuthority("ADMIN"))));
        PayzyProperties properties = mock(PayzyProperties.class);
        when(properties.isConfiguredForInitiation()).thenReturn(true);
        when(properties.initiationStatus()).thenReturn(HostedCheckoutStatus.AVAILABLE);
        when(properties.isAdminOnly()).thenReturn(true);
        when(properties.getShopId()).thenReturn("1838");
        when(properties.getTestMode()).thenReturn("off");
        Order order = new Order(); order.setId(17L); order.setPaymentMethod("PAYZY");
        order.setPaymentStatus("PENDING"); order.setTotalAmount(14000.0); order.setDeliveryCharge(400.0);
        OrderItem item = new OrderItem(); item.setOrder(order); item.setPrice(13600.0); item.setQuantity(1);
        order.getOrderItems().add(item);
        OrderService orders = mock(OrderService.class);
        when(orders.getOrderById(17L, "buyer@example.test")).thenReturn(order);
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        AtomicReference<PaymentTransaction> stored = new AtomicReference<>();
        when(payments.saveAndFlush(any())).thenAnswer(call -> {
            PaymentTransaction attempt = call.getArgument(0); stored.set(attempt); return attempt;
        });
        when(payments.findByOrderId(17L)).thenAnswer(ignored -> Optional.ofNullable(stored.get()));
        when(payments.findByOrderIdForUpdate(17L)).thenAnswer(ignored -> Optional.ofNullable(stored.get()));
        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository.findByIdForUpdate(17L)).thenReturn(Optional.of(order));
        OrderPlacementService placement = mock(OrderPlacementService.class);
        AtomicBoolean newOrder = new AtomicBoolean(true);
        when(placement.placeDirectPayzy(anyString(), any(), eq("buyer@example.test"), any()))
                .thenAnswer(call -> {
                    if (newOrder.getAndSet(false)) {
                        Consumer<Order> createPayment = call.getArgument(3);
                        createPayment.accept(order);
                    }
                    return order;
                });
        PayzyCheckoutAdapter adapter = mock(PayzyCheckoutAdapter.class);
        when(adapter.prepare(eq(order), any(), anyString(), eq("Colombo"), eq("Western"), eq(properties)))
                .thenReturn(new PayzyCheckoutAdapter.SignedRequest(Map.of(), "canonical", "signature", "{}"));
        PayzyGatewayClient gateway = mock(PayzyGatewayClient.class);
        when(gateway.createCheckout("{}")).thenThrow(new PayzyGatewayClient.GatewayException("timeout"));
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        var service = new PayzyPaymentService(properties, orders, placement, payments,
                mock(PaymentObservationRepository.class), orderRepository, mock(CartService.class), adapter, gateway, manager);
        DirectOrderRequestDTO request = new DirectOrderRequestDTO(); request.setCity("Colombo"); request.setState("Western");
        String key = UUID.randomUUID().toString();

        var first = service.checkoutDirect(key, request, "buyer@example.test");
        assertNull(first.checkoutUrl());
        assertEquals("REQUIRES_VERIFICATION", first.paymentStatus());
        assertEquals("REQUIRES_VERIFICATION", order.getPaymentStatus());
        assertEquals("UNCERTAIN", stored.get().getCheckoutState());
        assertEquals("CHECKOUT_RESULT_UNKNOWN", stored.get().getVerificationIssue());
        assertNotNull(stored.get().getSignedFieldsJson());
        assertEquals("14000.00", stored.get().getExpectedAmount().toPlainString());
        assertEquals("13600.00", stored.get().getXAmount().toPlainString());
        assertEquals("400.00", stored.get().getXFreight().toPlainString());
        var second = service.checkoutDirect(key, request, "buyer@example.test");
        assertEquals(first.paymentReference(), second.paymentReference());
        assertNull(second.checkoutUrl());
        verify(gateway, times(1)).createCheckout("{}");
    }
}

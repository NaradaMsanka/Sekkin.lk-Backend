package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.Cart;
import com.cosmetic.ecommerce.entity.CartItem;
import com.cosmetic.ecommerce.entity.Product;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.ProductRepository;
import com.cosmetic.ecommerce.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BankTransferOrderTest {
    @Mock OrderRepository orders;
    @Mock CartService carts;
    @Mock ProductRepository products;
    @Mock UserRepository users;
    @Mock PromotionService promotions;
    @InjectMocks OrderService service;

    private Product product() {
        Product product = new Product(); product.setId(7L); product.setName("Serum");
        product.setPrice(new BigDecimal("5800.00")); product.setStockQuantity(3);
        return product;
    }

    @Test void fivePercentAppliesAfterCouponAndNeverReducesDelivery() {
        var promotion = new OrderPricing.PromotionRule("SAVE10", new BigDecimal("10"), Set.of(7L));
        var totals = OrderPricing.calculate(List.of(new OrderPricing.Line(product(), 1)), promotion, true, true);
        assertEquals(new BigDecimal("580.00"), totals.couponDiscount());
        assertEquals(new BigDecimal("261.00"), totals.bankTransferDiscount());
        assertEquals(new BigDecimal("400.00"), totals.deliveryCharge());
        assertEquals(new BigDecimal("5359.00"), totals.total());
        assertEquals(new BigDecimal("5620.00"), OrderPricing.calculate(List.of(new OrderPricing.Line(product(), 1)), promotion).total());
    }

    @Test void directOrderStoresDiscountAndRejectsAnUndiscountedExpectedTotal() {
        Product product = product();
        User buyer = new User(); buyer.setEmail("buyer@example.test");
        when(users.findByEmailForUpdate(buyer.getEmail())).thenReturn(buyer);
        when(products.findByIdForUpdate(7L)).thenReturn(Optional.of(product));
        when(orders.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        DirectOrderRequestDTO request = new DirectOrderRequestDTO();
        request.setProductId(7L); request.setQuantity(1); request.setPaymentMethod("BANK_TRANSFER");
        request.setExpectedTotal(new BigDecimal("6200.00"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.createBankTransferDirectOrder(request, buyer.getEmail(), null, null)).getStatusCode().value());
        assertEquals(3, product.getStockQuantity());
        request.setExpectedTotal(new BigDecimal("5910.00")); // 5800 - 290 + 400
        Order order = service.createBankTransferDirectOrder(request, buyer.getEmail(), null, null);
        assertEquals("BANK_TRANSFER", order.getPaymentMethod());
        assertEquals("PENDING", order.getPaymentStatus());
        assertEquals(290.0, order.getBankTransferDiscount());
        assertEquals(5910.0, order.getTotalAmount());
        assertEquals(2, product.getStockQuantity());
    }

    @Test void cartBankTransferUsesTheSameDiscountAndClearsTheCart() {
        Product product = product();
        User buyer = new User(); buyer.setEmail("buyer@example.test");
        CartItem item = new CartItem(); item.setProduct(product); item.setQuantity(1);
        Cart cart = new Cart(); cart.setUser(buyer); cart.getItems().add(item);
        when(carts.getCart(buyer.getEmail())).thenReturn(cart);
        when(products.findByIdForUpdate(7L)).thenReturn(Optional.of(product));
        when(orders.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        Order order = service.createBankTransferCartOrder(buyer.getEmail(), "Test address", null,
                new BigDecimal("5910.00"), null, null,
                List.of(new com.cosmetic.ecommerce.dto.CartOrderRequestDTO.CartLine(7L, 1)),
                "0700000000", "Buyer", buyer.getEmail(), null);
        assertEquals("BANK_TRANSFER", order.getPaymentMethod());
        assertEquals("PENDING", order.getPaymentStatus());
        assertEquals(290.0, order.getBankTransferDiscount());
        assertEquals(5910.0, order.getTotalAmount());
        verify(carts).clearCart(buyer.getEmail());
    }

    @Test void verificationRequiresExactClearedAmountBeforeAcceptance() {
        Order order = new Order(); order.setId(5L); order.setStatus("PENDING"); order.setPaymentMethod("BANK_TRANSFER");
        order.setPaymentStatus("PENDING"); order.setInventoryReserved(true); order.setTotalAmount(5910.0);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(order));
        when(orders.save(order)).thenReturn(order);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.acceptOrder(5L, "accepted-1", "admin@example.test")).getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.verifyBankTransfer(5L, new BigDecimal("5909.99"), "statement-1", "admin@example.test")).getStatusCode().value());
        service.verifyBankTransfer(5L, new BigDecimal("5910.00"), "statement-1", "admin@example.test");
        assertEquals("PAID", order.getPaymentStatus());
        assertNotNull(order.getBankTransferVerifiedAt());
        assertEquals("statement-1", order.getBankTransferReference());
        service.verifyBankTransfer(5L, new BigDecimal("5910.00"), "statement-1", "another-admin@example.test");
        assertEquals("admin@example.test", order.getBankTransferVerifiedBy());
        verify(orders, times(1)).save(order);
        service.acceptOrder(5L, "accepted-1", "admin@example.test");
        assertEquals("PROCESSING", order.getStatus());
    }

    @Test void verifiedTransferReplayAfterAcceptancePreservesAuditAndRequiresOriginalDetails() {
        Order order = new Order(); order.setId(6L); order.setStatus("PENDING"); order.setPaymentMethod("BANK_TRANSFER");
        order.setPaymentStatus("PENDING"); order.setInventoryReserved(true); order.setTotalAmount(5910.0);
        when(orders.findByIdForUpdate(6L)).thenReturn(Optional.of(order));
        when(orders.save(order)).thenReturn(order);
        service.verifyBankTransfer(6L, new BigDecimal("5910.00"), "statement-2", "admin@example.test");
        service.acceptOrder(6L, "accepted-2", "admin@example.test");
        var verifiedAt = order.getBankTransferVerifiedAt();
        var acceptedAt = order.getAcceptedAt();
        clearInvocations(orders);

        assertSame(order, service.verifyBankTransfer(6L, new BigDecimal("5910.00"), "statement-2", "another-admin@example.test"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.verifyBankTransfer(6L, new BigDecimal("5909.99"), "statement-2", "admin@example.test")).getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.verifyBankTransfer(6L, new BigDecimal("5910.00"), "different-statement", "admin@example.test")).getStatusCode().value());
        assertEquals("PROCESSING", order.getStatus());
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals(verifiedAt, order.getBankTransferVerifiedAt());
        assertEquals(acceptedAt, order.getAcceptedAt());
        assertEquals("admin@example.test", order.getBankTransferVerifiedBy());
        assertEquals("statement-2", order.getBankTransferReference());
        verify(orders, never()).save(any());
    }

    @Test void unreservedHistoricalBankOrdersRequireReviewBeforePaymentVerification() {
        for (Boolean reserved : new Boolean[]{null, false}) {
            Order order = new Order(); order.setId(8L); order.setPaymentMethod("BANK_TRANSFER");
            order.setPaymentStatus("PENDING"); order.setStatus("PENDING"); order.setTotalAmount(5910.0);
            order.setInventoryReserved(reserved);
            when(orders.findByIdForUpdate(8L)).thenReturn(Optional.of(order));
            assertEquals(409, assertThrows(ResponseStatusException.class,
                    () -> service.verifyBankTransfer(8L, new BigDecimal("5910.00"), "statement-8", "admin@example.test"))
                    .getStatusCode().value());
            assertEquals("PENDING", order.getPaymentStatus()); assertNull(order.getBankTransferVerifiedAt());
        }
        verify(orders, never()).save(any());
    }
}

package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.OrderController;
import com.cosmetic.ecommerce.dto.CartOrderRequestDTO;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.Product;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(OrderController.class)
@Import({SecurityConfig.class, JwtFilter.class})
@WithMockUser(username = "buyer@example.test", authorities = "USER")
class BankTransferCheckoutControllerTest {
    private static final String KEY = "457e5dc6-0842-400b-8f9b-647bd92fe0b4";
    private static final String DIRECT = """
            {"productId":7,"quantity":1,"name":"Test buyer","phoneNumber":"0770000000",
             "email":"buyer@example.test","address":"Test address, Colombo","paymentMethod":"BANK_TRANSFER",
             "expectedTotal":7810.00}
            """;
    @Autowired MockMvc mvc;
    @MockBean OrderService orders;
    @MockBean OrderPlacementService placement;
    @MockBean JwtUtil jwt;
    @MockBean UserRepository users;

    private Order bankOrder() {
        Order order = new Order(); order.setId(21L); order.setPaymentMethod("BANK_TRANSFER");
        order.setPaymentStatus("PENDING"); order.setStatus("PENDING");
        order.setDeliveryCharge(400.0); order.setBankTransferDiscount(390.0); order.setTotalAmount(7810.0);
        Product product = new Product(); product.setName("Test product");
        OrderItem item = new OrderItem(); item.setProduct(product); item.setQuantity(1); item.setPrice(7800.0);
        order.setOrderItems(List.of(item));
        return order;
    }

    @Test void directBankTransferAcceptsTheBrowserPayloadAndReturnsPendingDiscountedReceipt() throws Exception {
        when(placement.placeDirectBankTransfer(eq(KEY), any(DirectOrderRequestDTO.class), eq("buyer@example.test")))
                .thenReturn(bankOrder());
        mvc.perform(post("/api/orders/direct/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content(DIRECT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(21))
                .andExpect(jsonPath("$.paymentMethod").value("BANK_TRANSFER"))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.bankTransferDiscount").value(390.0))
                .andExpect(jsonPath("$.deliveryCharge").value(400.0))
                .andExpect(jsonPath("$.totalAmount").value(7810.0));
    }

    @Test void cartBankTransferAcceptsTheBrowserPayload() throws Exception {
        when(placement.placeCartBankTransfer(eq(KEY), any(CartOrderRequestDTO.class), eq("buyer@example.test")))
                .thenReturn(bankOrder());
        mvc.perform(post("/api/orders/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content("""
                            {"shippingAddress":"Test address, Colombo","customerPhone":"0770000000",
                             "customerName":"Test buyer","customerEmail":"buyer@example.test",
                             "expectedTotal":7810.00,"cartItems":[{"productId":7,"quantity":1}]}
                            """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(21))
                .andExpect(jsonPath("$.bankTransferDiscount").value(390.0))
                .andExpect(jsonPath("$.totalAmount").value(7810.0));
    }

    @Test void validationFailureProvidesAUsefulMessageWithoutCallingCheckout() throws Exception {
        mvc.perform(post("/api/orders/direct/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content(DIRECT.replace("Test buyer", "")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Customer name is required"));
        verifyNoInteractions(placement);
    }

    @Test void priceConflictKeepsItsStatusAndExplanation() throws Exception {
        when(placement.placeDirectBankTransfer(anyString(), any(), anyString()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Prices changed. Review the displayed total."));
        mvc.perform(post("/api/orders/direct/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content(DIRECT))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Prices changed. Review the displayed total."));
    }

    @Test void unavailableCheckoutPreservesRetryAfterHeader() throws Exception {
        when(placement.placeDirectBankTransfer(anyString(), any(), anyString())).thenThrow(
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ordering is temporarily unavailable.") {
                    @Override public HttpHeaders getHeaders() {
                        HttpHeaders headers = new HttpHeaders(); headers.set(HttpHeaders.RETRY_AFTER, "60"); return headers;
                    }
                });
        mvc.perform(post("/api/orders/direct/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content(DIRECT))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.message").value("Ordering is temporarily unavailable."));
    }

    @Test void invalidJsonDoesNotExposeRequestOrDeserializerDetails() throws Exception {
        mvc.perform(post("/api/orders/direct/bank-transfer").header("Idempotency-Key", KEY)
                        .contentType("application/json").content("{\"privateField\":\"private-value\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Check your order details and try again."));
        verifyNoInteractions(placement);
    }
}

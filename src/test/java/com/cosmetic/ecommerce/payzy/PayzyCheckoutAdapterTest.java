package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Candidate serializer checks; these are not a Payzy accepted test vector. */
class PayzyCheckoutAdapterTest {
    private final PayzyCheckoutAdapter adapter = new PayzyCheckoutAdapter(new ObjectMapper());

    private PayzyProperties properties() {
        PayzyProperties p = mock(PayzyProperties.class);
        when(p.getShopId()).thenReturn("1838");
        when(p.getShopSecret()).thenReturn("synthetic-test-secret");
        when(p.getTestMode()).thenReturn("on");
        when(p.getResponseUrl()).thenReturn("https://api.sekkin.lk/api/payments/payzy/return");
        return p;
    }

    private Order order() {
        Order order = new Order(); order.setCustomerName("Fixture Buyer");
        order.setCustomerPhone("0771234567"); order.setCustomerEmail("fixture@example.test");
        order.setShippingAddress("17 Test Road"); order.setPostalCode("10100");
        return order;
    }

    @Test void exactSubmittedFieldsAndSnapshotUseMerchandiseAndFreightOnce() throws Exception {
        var request = adapter.prepare(order(), new PayzyAmounts(new BigDecimal("13600.00"),
                new BigDecimal("400.00"), new BigDecimal("14000.00")),
                "SK-synthetic-reference", "Colombo", "Western", properties());
        var json = new ObjectMapper().readTree(request.json());
        assertEquals("13600.00", json.path("x_amount").asText());
        assertEquals("400.00", json.path("x_freight").asText());
        assertEquals("SK-synthetic-reference", json.path("x_order_id").asText());
        assertEquals("Fixture", json.path("x_first_name").asText());
        assertEquals("Buyer", json.path("x_last_name").asText());
        assertEquals("Western", json.path("x_state").asText());
        assertEquals("Colombo", json.path("x_city").asText());
        assertEquals("10100", json.path("x_ship_to_zip").asText());
        assertEquals(String.join(",", PayzySignatureService.FIELD_ORDER), json.path("signed_field_names").asText());
        assertEquals(request.signature(), json.path("signature").asText());
        assertEquals(PayzySignatureService.sign(request.canonical(), "synthetic-test-secret"), request.signature());
        assertFalse(request.json().contains("synthetic-test-secret"));
    }

    @Test void missingProviderRequiredDeliveryDetailsCannotCreateSignedCheckout() {
        Order order = order(); order.setPostalCode(null);
        var amounts = new PayzyAmounts(new BigDecimal("13600.00"), new BigDecimal("400.00"), new BigDecimal("14000.00"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> adapter.prepare(order, amounts, "SK-synthetic-reference", "Colombo", "Western", properties()));
    }
}

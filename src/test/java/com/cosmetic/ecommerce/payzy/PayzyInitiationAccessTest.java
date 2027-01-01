package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import com.cosmetic.ecommerce.service.OrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayzyInitiationAccessTest {
    private final PayzyProperties properties = mock(PayzyProperties.class);
    private final OrderService orders = mock(OrderService.class);
    private final PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
    private final PayzyPaymentService service = new PayzyPaymentService(properties, orders, transactions);

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    private static UsernamePasswordAuthenticationToken account(String email, String role) {
        return new UsernamePasswordAuthenticationToken(email, null, List.of(new SimpleGrantedAuthority(role)));
    }

    @Test void availabilityIsScopedToCurrentAccountAndTemporarySetting() {
        when(properties.initiationStatus()).thenReturn(HostedCheckoutStatus.AVAILABLE);
        when(properties.isAdminOnly()).thenReturn(true);
        assertFalse(service.isAvailableFor(null));
        assertFalse(service.isAvailableFor(account("buyer@example.test", "USER")));
        assertTrue(service.isAvailableFor(account("admin@example.test", "ADMIN")));
        when(properties.isAdminOnly()).thenReturn(false);
        assertTrue(service.isAvailableFor(account("buyer@example.test", "USER")));
        assertFalse(service.isAvailableFor(null));
        when(properties.initiationStatus()).thenReturn(HostedCheckoutStatus.INVALID_URLS);
        assertEquals(HostedCheckoutStatus.UNAVAILABLE, service.availabilityFor(account("buyer@example.test", "USER")));
        assertEquals(HostedCheckoutStatus.INVALID_URLS, service.availabilityFor(account("admin@example.test", "ADMIN")));
    }

    @Test void customerAndGuestCannotReachCartDirectOrLegacyInitiation() {
        when(properties.isConfiguredForInitiation()).thenReturn(true);
        when(properties.initiationStatus()).thenReturn(HostedCheckoutStatus.AVAILABLE);
        when(properties.isAdminOnly()).thenReturn(true);
        SecurityContextHolder.getContext().setAuthentication(account("buyer@example.test", "USER"));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.checkoutCart("key", null, "buyer@example.test")).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.checkoutDirect("key", null, "buyer@example.test")).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.initiate(1L, "buyer@example.test")).getStatusCode());
        SecurityContextHolder.clearContext();
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> service.checkoutCart("key", null, "buyer@example.test")).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> service.checkoutDirect("key", null, "buyer@example.test")).getStatusCode());
        verifyNoInteractions(orders, transactions);
    }

    @Test void principalCannotBeSubstitutedForAnotherAccount() {
        when(properties.isConfiguredForInitiation()).thenReturn(true);
        when(properties.initiationStatus()).thenReturn(HostedCheckoutStatus.AVAILABLE);
        when(properties.isAdminOnly()).thenReturn(true);
        SecurityContextHolder.getContext().setAuthentication(account("admin@example.test", "ADMIN"));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.checkoutDirect("key", null, "another@example.test")).getStatusCode());
        verifyNoInteractions(orders, transactions);
    }
}

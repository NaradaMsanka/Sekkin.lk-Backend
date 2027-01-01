package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import com.cosmetic.ecommerce.security.RequestThrottle;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PayzyPaymentController.class, properties = {
        "security.jwt.secret=synthetic-payzy-role-test-key-000000000000",
        "app.payzy.admin-only=true"
})
@Import({SecurityConfig.class, JwtFilter.class, JwtUtil.class, PayzyProperties.class})
class PayzyAdminSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockBean UserRepository users;
    @MockBean RequestThrottle throttle;
    @MockBean PayzyPaymentService payments;
    @MockBean PayzyReturnService returns;

    private final User account = new User();

    @BeforeEach void setup() {
        account.setEmail("admin@example.test"); account.setRole("ADMIN");
        when(users.findByEmail(account.getEmail())).thenReturn(account);
        when(payments.availabilityFor(nullable(Authentication.class))).thenAnswer(call ->
                HostedCheckoutStatus.forAccount(call.getArgument(0), true, HostedCheckoutStatus.AVAILABLE));
        when(payments.checkoutCart(anyString(), any(), eq(account.getEmail())))
                .thenReturn(new PayzyPaymentService.CheckoutStart(7L, "SK-test", "https://checkout.payzypay.xyz/test", "PENDING"));
        when(payments.checkoutDirect(anyString(), any(), eq(account.getEmail())))
                .thenReturn(new PayzyPaymentService.CheckoutStart(8L, "SK-test-direct", "https://checkout.payzypay.xyz/test", "PENDING"));
    }

    private String token() { return "Bearer " + jwt.generateToken(account.getEmail(), "ADMIN"); }
    private String key() { return UUID.randomUUID().toString(); }

    private String cartBody() {
        return """
                {"shippingAddress":"Synthetic address","customerPhone":"0000000000",
                 "city":"Colombo","state":"Western","expectedTotal":14000,
                 "cartItems":[{"productId":1,"quantity":1}]}
                """;
    }

    private String directBody() {
        return """
                {"productId":1,"quantity":1,"name":"Synthetic admin","phoneNumber":"0000000000",
                 "address":"Synthetic address","email":"contact@example.test","paymentMethod":"PAYZY",
                 "city":"Colombo","state":"Western","expectedTotal":14000}
                """;
    }

    @Test void adminCanReachBothCheckoutPathsUsingCurrentPrincipal() throws Exception {
        String token = token();
        mvc.perform(post("/api/payments/payzy/checkout/cart").header("Authorization", token)
                        .header("Idempotency-Key", key()).contentType("application/json").content(cartBody()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(7));
        mvc.perform(post("/api/payments/payzy/checkout/direct").header("Authorization", token)
                        .header("Idempotency-Key", key()).contentType("application/json").content(directBody()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(8));
        verify(payments).checkoutCart(anyString(), any(), eq(account.getEmail()));
        verify(payments).checkoutDirect(anyString(), any(), eq(account.getEmail()));
    }

    @Test void guestAndCurrentCustomerCannotInitiateAnyPayzyRoute() throws Exception {
        for (var request : java.util.List.of(
                post("/api/payments/payzy/checkout/cart").header("Idempotency-Key", key())
                        .contentType("application/json").content(cartBody()),
                post("/api/payments/payzy/checkout/direct").header("Idempotency-Key", key())
                        .contentType("application/json").content(directBody()),
                post("/api/payments/payzy/initiate").contentType("application/json").content("{\"orderId\":7}"))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
            account.setRole("USER");
            mvc.perform(request.header("Authorization", token())).andExpect(status().isForbidden());
        }
        verify(payments, never()).checkoutCart(anyString(), any(), anyString());
        verify(payments, never()).checkoutDirect(anyString(), any(), anyString());
        verify(payments, never()).initiate(anyLong(), anyString());
    }

    @Test void availabilityChangesWithDatabaseRoleAndNeverExposesModeToGuestOrCustomer() throws Exception {
        String token = token();
        mvc.perform(get("/api/payments/payzy/availability").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.testMode").value("on"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("Authorization")));
        account.setRole("USER");
        mvc.perform(get("/api/payments/payzy/availability").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("ADMIN_ONLY"))
                .andExpect(jsonPath("$.testMode").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/payments/payzy/availability"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("SIGN_IN_REQUIRED"))
                .andExpect(jsonPath("$.testMode").value(org.hamcrest.Matchers.nullValue()));
        when(users.findByEmail(account.getEmail())).thenThrow(new RuntimeException("temporarily offline"));
        mvc.perform(get("/api/payments/payzy/availability").header("Authorization", token))
                .andExpect(status().isServiceUnavailable());
    }
}

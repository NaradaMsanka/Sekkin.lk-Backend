package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.RequestValidationAdvice;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PayHerePaymentController.class,
        properties = "security.jwt.secret=synthetic-payhere-security-test-key-000000")
@Import({SecurityConfig.class, JwtFilter.class, JwtUtil.class, RequestValidationAdvice.class})
class PayHereSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockBean UserRepository users;
    @MockBean PayHerePaymentService payments;
    @MockBean PayHereProperties properties;

    private User user(String email, String role) {
        User u = new User();
        u.setEmail(email);
        u.setRole(role);
        return u;
    }

    @Test void availabilityAndCheckoutRoutesEnforceAuthentication() throws Exception {
        when(properties.isSandbox()).thenReturn(true);
        when(payments.isAvailableFor(any())).thenAnswer(inv -> {
            var auth = (org.springframework.security.core.Authentication) inv.getArgument(0);
            return auth != null && auth.isAuthenticated()
                    && !(auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken);
        });

        mvc.perform(get("/api/payments/payhere/availability"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.available").value(false));

        when(users.findByEmail("buyer@example.test")).thenReturn(user("buyer@example.test", "USER"));
        String token = "Bearer " + jwt.generateToken("buyer@example.test", "USER");

        mvc.perform(get("/api/payments/payhere/availability").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.sandbox").value(true));

        mvc.perform(post("/api/payments/payhere/checkout/cart")
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/payments/payhere/orders/1/status"))
                .andExpect(status().isUnauthorized());
    }

    @Test void notifyWebhookIsPublicWithoutJwtAndReturnsBadRequestOnInvalidSignature() throws Exception {
        mvc.perform(post("/api/payments/payhere/notify")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("merchant_id", "1211149")
                        .param("order_id", "SKPH-1")
                        .param("payhere_amount", "2900.00")
                        .param("payhere_currency", "LKR")
                        .param("status_code", "2")
                        .param("md5sig", "VALID"))
                .andExpect(status().isOk());
        verify(payments).handleNotification(any(Map.class));

        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid PayHere notification signature"))
                .when(payments).handleNotification(any(Map.class));
        mvc.perform(post("/api/payments/payhere/notify")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("merchant_id", "1211149")
                        .param("order_id", "SKPH-1")
                        .param("md5sig", "BAD"))
                .andExpect(status().isBadRequest());
    }
}

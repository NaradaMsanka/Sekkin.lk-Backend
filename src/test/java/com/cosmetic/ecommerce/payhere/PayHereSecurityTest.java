package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.RequestValidationAdvice;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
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
        when(payments.availabilityFor(any())).thenAnswer(inv ->
                HostedCheckoutStatus.forAccount(inv.getArgument(0), false, HostedCheckoutStatus.AVAILABLE));

        mvc.perform(get("/api/payments/payhere/availability"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("SIGN_IN_REQUIRED"));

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

    @Test void onlyCurrentAdminsSeeConfigurationIssuesAndMayInitiate() throws Exception {
        when(properties.isAdminOnly()).thenReturn(true);
        when(payments.availabilityFor(any())).thenAnswer(inv ->
                HostedCheckoutStatus.forAccount(inv.getArgument(0), true, HostedCheckoutStatus.CREDENTIALS_MISSING));
        var account = user("admin@example.test", "ADMIN");
        when(users.findByEmail(account.getEmail())).thenReturn(account);
        String token = "Bearer " + jwt.generateToken(account.getEmail(), "ADMIN");
        String url = "/api/payments/payhere/availability";
        mvc.perform(get(url).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("CREDENTIALS_MISSING"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("Authorization")));
        account.setRole("USER");
        mvc.perform(get(url).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("ADMIN_ONLY"));
        for (String path : java.util.List.of("cart", "direct")) {
            mvc.perform(post("/api/payments/payhere/checkout/" + path).header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        account.setSessionVersion(1);
        mvc.perform(get(url).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("SIGN_IN_REQUIRED"));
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

    @Test void signedInCustomerCanUseBothCheckoutRoutesWhenAdminGateIsOff() throws Exception {
        when(properties.isAdminOnly()).thenReturn(false);
        when(users.findByEmail("buyer@example.test")).thenReturn(user("buyer@example.test", "USER"));
        when(payments.checkoutCart(any(), any(), eq("buyer@example.test")))
                .thenReturn(new PayHerePaymentService.CheckoutStart(7L, "SKPH-cart", "PENDING", false,
                        PayHereProperties.LIVE_CHECKOUT_URL, Map.of()));
        when(payments.checkoutDirect(any(), any(), eq("buyer@example.test")))
                .thenReturn(new PayHerePaymentService.CheckoutStart(8L, "SKPH-direct", "PENDING", false,
                        PayHereProperties.LIVE_CHECKOUT_URL, Map.of()));

        String token = "Bearer " + jwt.generateToken("buyer@example.test", "USER");
        mvc.perform(post("/api/payments/payhere/checkout/cart")
                        .header("Authorization", token)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"Synthetic address\",\"customerPhone\":\"0000000000\",\"city\":\"Colombo\",\"expectedTotal\":14000,\"cartItems\":[{\"productId\":1,\"quantity\":1}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(7));
        mvc.perform(post("/api/payments/payhere/checkout/direct")
                        .header("Authorization", token)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":1,\"quantity\":1,\"name\":\"Synthetic buyer\",\"phoneNumber\":\"0000000000\",\"address\":\"Synthetic address\",\"email\":\"buyer@example.test\",\"paymentMethod\":\"PAYHERE\",\"city\":\"Colombo\",\"expectedTotal\":14000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(8));
        verify(payments).checkoutCart(any(), any(), eq("buyer@example.test"));
        verify(payments).checkoutDirect(any(), any(), eq("buyer@example.test"));
    }
}

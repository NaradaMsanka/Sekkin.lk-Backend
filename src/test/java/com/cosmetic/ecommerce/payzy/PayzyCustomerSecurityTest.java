package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.security.RequestThrottle;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PayzyPaymentController.class, properties = {
        "security.jwt.secret=synthetic-payzy-customer-test-key-00000000",
        "app.payzy.admin-only=false"
})
@Import({SecurityConfig.class, JwtFilter.class, JwtUtil.class, PayzyProperties.class})
class PayzyCustomerSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockBean UserRepository users;
    @MockBean RequestThrottle throttle;
    @MockBean PayzyPaymentService payments;
    @MockBean PayzyReturnService returns;

    @Test void signedInCustomerCanUseBothCheckoutRoutesWhenAdminGateIsOff() throws Exception {
        User customer = new User();
        customer.setEmail("buyer@example.test");
        customer.setRole("USER");
        when(users.findByEmail(customer.getEmail())).thenReturn(customer);
        when(payments.isAvailableFor(nullable(org.springframework.security.core.Authentication.class)))
                .thenAnswer(call -> {
                    var authentication = (org.springframework.security.core.Authentication) call.getArgument(0);
                    return authentication != null && authentication.isAuthenticated()
                            && !(authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken);
                });
        when(payments.checkoutCart(anyString(), any(), eq(customer.getEmail())))
                .thenReturn(new PayzyPaymentService.CheckoutStart(7L, "SK-cart", "https://checkout.payzypay.xyz/test", "PENDING"));
        when(payments.checkoutDirect(anyString(), any(), eq(customer.getEmail())))
                .thenReturn(new PayzyPaymentService.CheckoutStart(8L, "SK-direct", "https://checkout.payzypay.xyz/test", "PENDING"));

        String token = "Bearer " + jwt.generateToken(customer.getEmail(), "USER");
        mvc.perform(get("/api/payments/payzy/availability").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true));
        mvc.perform(post("/api/payments/payzy/checkout/cart").header("Authorization", token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json")
                        .content("{\"shippingAddress\":\"Synthetic address\",\"customerPhone\":\"0000000000\",\"city\":\"Colombo\",\"state\":\"Western\",\"expectedTotal\":14000,\"cartItems\":[{\"productId\":1,\"quantity\":1}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(7));
        mvc.perform(post("/api/payments/payzy/checkout/direct").header("Authorization", token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json")
                        .content("{\"productId\":1,\"quantity\":1,\"name\":\"Synthetic buyer\",\"phoneNumber\":\"0000000000\",\"address\":\"Synthetic address\",\"email\":\"buyer@example.test\",\"paymentMethod\":\"PAYZY\",\"city\":\"Colombo\",\"state\":\"Western\",\"expectedTotal\":14000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(8));
        verify(payments).checkoutCart(anyString(), any(), eq(customer.getEmail()));
        verify(payments).checkoutDirect(anyString(), any(), eq(customer.getEmail()));

        mvc.perform(get("/api/payments/payzy/availability"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        mvc.perform(post("/api/payments/payzy/checkout/cart")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }
}

package com.cosmetic.ecommerce.security;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.BankTransferPaymentController;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = BankTransferPaymentController.class, properties = "app.checkout.enabled=true")
@Import({SecurityConfig.class, JwtFilter.class})
class BankTransferAvailabilityTest {
    @Autowired MockMvc mvc;
    @MockBean JwtUtil jwt;
    @MockBean UserRepository users;

    @Test void availabilityIsPublicAndCannotBeCached() throws Exception {
        mvc.perform(get("/api/payments/bank-transfer/availability"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test void publicAccessDoesNotExtendToOtherMethodsOrBankOrderPlacement() throws Exception {
        mvc.perform(post("/api/payments/bank-transfer/availability")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/bank-transfer")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/direct/bank-transfer")).andExpect(status().isUnauthorized());
    }

    @Test void availabilityFollowsTheOrderingSwitch() {
        assertFalse(new BankTransferPaymentController(false).availability().getBody().available());
    }
}

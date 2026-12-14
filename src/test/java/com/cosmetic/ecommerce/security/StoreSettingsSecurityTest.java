package com.cosmetic.ecommerce.security;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.RequestValidationAdvice;
import com.cosmetic.ecommerce.controller.StoreSettingsController;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.service.StoreSettingsService;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = StoreSettingsController.class,
        properties = "security.jwt.secret=synthetic-store-settings-test-key-000000")
@Import({SecurityConfig.class, JwtFilter.class, JwtUtil.class, RequestValidationAdvice.class})
class StoreSettingsSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockBean UserRepository users;
    @MockBean StoreSettingsService settings;

    private User user(String email, String role) {
        User u = new User();
        u.setEmail(email);
        u.setRole(role);
        return u;
    }

    private String bearer(String email, String role) {
        return "Bearer " + jwt.generateToken(email, role);
    }

    @Test void publicDeliveryFeeEndpointIsAccessibleWithoutAuthAndOmitsOperatorMetadata() throws Exception {
        when(settings.getDeliveryFeeSetting()).thenReturn(new StoreSettingsService.DeliveryFeeSetting(
                false, new BigDecimal("0.00"), LocalDateTime.of(2026, 12, 14, 22, 0), "admin@sekkin.lk"));

        mvc.perform(get("/api/store/delivery-fee"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.deliveryCharge").value(0.00))
                .andExpect(jsonPath("$.updatedBy").doesNotExist());
    }

    @Test void adminDeliveryFeeRoutesRejectAnonymousAndStandardUsers() throws Exception {
        mvc.perform(get("/api/admin/settings/delivery-fee")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/settings/delivery-fee")
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andExpect(status().isUnauthorized());

        when(users.findByEmail("user@example.test")).thenReturn(user("user@example.test", "USER"));
        String userToken = bearer("user@example.test", "USER");

        mvc.perform(get("/api/admin/settings/delivery-fee").header("Authorization", userToken))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/settings/delivery-fee").header("Authorization", userToken)
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(settings);
    }

    @Test void adminCanReadAndToggleDeliveryFeeAndInvalidPayloadIsRejected() throws Exception {
        when(users.findByEmail("admin@sekkin.lk")).thenReturn(user("admin@sekkin.lk", "ADMIN"));
        String adminToken = bearer("admin@sekkin.lk", "ADMIN");

        LocalDateTime now = LocalDateTime.of(2026, 12, 14, 22, 30);
        when(settings.getDeliveryFeeSetting()).thenReturn(new StoreSettingsService.DeliveryFeeSetting(
                true, new BigDecimal("400.00"), now, "admin@sekkin.lk"));
        when(settings.setDeliveryFeeEnabled(false, "admin@sekkin.lk")).thenReturn(new StoreSettingsService.DeliveryFeeSetting(
                false, new BigDecimal("0.00"), now, "admin@sekkin.lk"));

        mvc.perform(get("/api/admin/settings/delivery-fee").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.deliveryCharge").value(400.00))
                .andExpect(jsonPath("$.updatedBy").value("admin@sekkin.lk"));

        mvc.perform(put("/api/admin/settings/delivery-fee").header("Authorization", adminToken)
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.deliveryCharge").value(0.00));

        mvc.perform(put("/api/admin/settings/delivery-fee").header("Authorization", adminToken)
                        .contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());

        verify(settings).setDeliveryFeeEnabled(false, "admin@sekkin.lk");
    }
}

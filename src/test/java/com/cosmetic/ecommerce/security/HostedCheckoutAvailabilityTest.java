package com.cosmetic.ecommerce.security;

import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Exercise both real availability endpoints, the JWT filter and current database roles together. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:hosted_availability;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "security.jwt.secret=synthetic-hosted-checkout-availability-test-key-000",
        "app.checkout.enabled=true", "app.payhere.enabled=true", "app.payzy.enabled=true",
        // Outdated VPS environment overrides must no longer change customer access.
        "app.payhere.admin-only=true", "app.payzy.admin-only=true",
        "app.payhere.sandbox=true", "app.payhere.merchant-id=123", "app.payhere.merchant-secret=test",
        "app.payhere.notify-url=https://api.example.test/api/payments/payhere/notify",
        "app.payzy.test-mode=on", "app.payzy.shop-id=123", "app.payzy.shop-secret=test",
        "app.payzy.checkout-allowed-hosts=checkout.example.test", "app.payzy.reconciliation-enabled=false",
        "app.payzy.response-url=https://api.example.test/api/payments/payzy/return"
})
@AutoConfigureMockMvc
@ActiveProfiles("isolated-availability")
class HostedCheckoutAvailabilityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired UserRepository users;

    @Test void customersAndAdminsHaveEqualAccessButRevokedSessionsCannotPay() throws Exception {
        var account = new User();
        account.setEmail("hosted-checkout@example.test");
        account.setRole("ADMIN");
        users.saveAndFlush(account);
        String token = "Bearer " + jwt.generateToken(account.getEmail(), "ADMIN");
        for (String provider : new String[]{"payhere", "payzy"}) {
            String url = "/api/payments/" + provider + "/availability";
            var response = mvc.perform(get(url).header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.reason").doesNotExist());
            if ("payhere".equals(provider)) response.andExpect(jsonPath("$.sandbox").value(true));
            else response.andExpect(jsonPath("$.testMode").value("on"));
        }

        account.setRole("USER");
        users.saveAndFlush(account);
        token = "Bearer " + jwt.generateToken(account.getEmail(), "USER");
        for (String provider : new String[]{"payhere", "payzy"}) {
            String base = "/api/payments/" + provider;
            mvc.perform(get(base + "/availability").header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                    .andExpect(jsonPath("$.access").value("ALL_SIGNED_IN_USERS"));
            for (String path : new String[]{"cart", "direct"}) {
                // Invalid payload reaches validation, without creating an order or contacting a gateway.
                mvc.perform(post(base + "/checkout/" + path).header("Authorization", token)
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .contentType("application/json").content("{}"))
                        .andExpect(status().isBadRequest());
            }
        }

        account.setRole("ADMIN");
        account.setSessionVersion(1);
        users.saveAndFlush(account);
        for (String provider : new String[]{"payhere", "payzy"}) {
            mvc.perform(get("/api/payments/" + provider + "/availability").header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                    .andExpect(jsonPath("$.reason").value("SIGN_IN_REQUIRED"));
        }
    }
}

package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Explicit, test-only sandbox probe. Its name excludes it from the normal Maven test scan.
 * It creates a checkout session, never visits the returned URL or submits payment details.
 */
class PayzySandboxHostProbe {
    private static final String SANDBOX_ENDPOINT = "https://api.payzypay.xyz/checkout/custom-checkout";
    private static final String MERCHANT_ENDPOINT = "https://api.payzy.lk/checkout/custom-checkout";

    @Test
    void observeHostedCheckoutHostnameOnly() {
        if (!"YES".equals(System.getenv("PAYZY_SANDBOX_HOST_PROBE_APPROVED")))
            fail("Set PAYZY_SANDBOX_HOST_PROBE_APPROVED=YES only for an approved sandbox request");
        if (!"on".equals(System.getenv("PAYZY_TEST_MODE")))
            fail("PAYZY_TEST_MODE must be on for the sandbox probe");
        if ("true".equalsIgnoreCase(System.getenv("PAYZY_ENABLED")))
            fail("PAYZY_ENABLED must remain false while discovering the hosted hostname");
        String endpoint = System.getenv("PAYZY_CHECKOUT_URL");
        if (!SANDBOX_ENDPOINT.equals(endpoint) && !MERCHANT_ENDPOINT.equals(endpoint))
            fail("PAYZY_CHECKOUT_URL must be an approved Payzy checkout endpoint");

        String shopId = requiredEnv("PAYZY_SHOP_ID");
        String secret = requiredEnv("PAYZY_SHOP_SECRET");
        String responseUrl = requiredEnv("PAYZY_RESPONSE_URL");
        String email = requiredEnv("PAYZY_HOST_PROBE_EMAIL");
        String phone = requiredEnv("PAYZY_HOST_PROBE_PHONE");
        URI callback;
        try { callback = URI.create(responseUrl); }
        catch (RuntimeException invalid) { fail("PAYZY_RESPONSE_URL is invalid"); return; }
        if (!PayzyProperties.safeHttps(callback)
                || !"/api/payments/payzy/return".equals(callback.getPath())
                || callback.getRawQuery() != null)
            fail("PAYZY_RESPONSE_URL must be the public HTTPS backend return route");

        Order order = new Order();
        order.setCustomerName("Sandbox Probe");
        order.setCustomerPhone(phone);
        order.setCustomerEmail(email);
        order.setShippingAddress("17 Test Road");
        order.setPostalCode("10100");

        PayzyProperties properties = mock(PayzyProperties.class);
        when(properties.getShopId()).thenReturn(shopId);
        when(properties.getShopSecret()).thenReturn(secret);
        when(properties.getTestMode()).thenReturn("on");
        when(properties.getResponseUrl()).thenReturn(responseUrl);

        ObjectMapper mapper = new ObjectMapper();
        String requestJson;
        try {
            requestJson = new PayzyCheckoutAdapter(mapper).prepare(order,
                    new PayzyAmounts(new BigDecimal("13600.00"), new BigDecimal("400.00"),
                            new BigDecimal("14000.00")),
                    "SK-" + UUID.randomUUID(), "Colombo", "Western", properties).json();
        } catch (RuntimeException invalid) {
            fail("Sandbox probe request could not be prepared; check approved test buyer and runtime configuration");
            return;
        }

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200 && response.statusCode() != 201)
                fail("Sandbox checkout returned HTTP " + response.statusCode()
                        + "; ask Payzy to verify the request contract");
            if (response.body() == null || response.body().length() > 262144)
                fail("Sandbox checkout response is empty or too large");
            JsonNode body = mapper.readTree(response.body());
            JsonNode nested = body == null ? null : body.path("data").get("url");
            JsonNode direct = body == null ? null : body.get("url");
            JsonNode urlNode = nested != null && nested.isTextual() ? nested : direct;
            if (urlNode == null || !urlNode.isTextual())
                fail("Sandbox checkout response has no supported URL field");
            URI hosted = URI.create(urlNode.asText());
            if (!PayzyProperties.safeHttps(hosted) || PayzyGatewayClient.isErrorCheckoutPath(hosted.getPath()))
                fail("Sandbox checkout returned an unsafe or error URL");
            System.out.println("OBSERVED_PAYZY_SANDBOX_CHECKOUT_HOST="
                    + hosted.getHost().toLowerCase(Locale.ROOT));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("Sandbox checkout probe was interrupted");
        } catch (Exception invalid) {
            fail("Sandbox checkout probe failed; no URL or response body was logged");
        }
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) fail(name + " must be set for the approved sandbox probe");
        return value;
    }
}

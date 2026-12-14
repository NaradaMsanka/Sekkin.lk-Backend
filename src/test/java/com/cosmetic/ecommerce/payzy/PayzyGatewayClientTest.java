package com.cosmetic.ecommerce.payzy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class PayzyGatewayClientTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private PayzyGatewayClient clientWithAllowedHost(String host) {
        PayzyProperties properties = new PayzyProperties();
        ReflectionTestUtils.setField(properties, "checkoutAllowedHosts", host);
        return new PayzyGatewayClient(properties, mapper);
    }

    @Test void checkoutAllowsHttp200And201WhileStatusRequiresHttp200() {
        assertTrue(PayzyGatewayClient.isAllowedStatus(200, true));
        assertTrue(PayzyGatewayClient.isAllowedStatus(201, true));
        assertFalse(PayzyGatewayClient.isAllowedStatus(500, true));
        assertTrue(PayzyGatewayClient.isAllowedStatus(200, false));
        assertFalse(PayzyGatewayClient.isAllowedStatus(201, false));
    }

    @Test void extractsApprovedTopLevelOrNestedCheckoutUrlAndRejectsErrorRedirects() throws Exception {
        PayzyGatewayClient client = clientWithAllowedHost("app.payzy.lk");
        assertEquals(URI.create("https://app.payzy.lk/fromwordpress/m19pudp"),
                client.extractCheckoutUrl(mapper.readTree("{\"url\":\"https://app.payzy.lk/fromwordpress/m19pudp\"}")));
        assertEquals(URI.create("https://app.payzy.lk/fromwordpress/abc1234"),
                client.extractCheckoutUrl(mapper.readTree("{\"data\":{\"url\":\"https://app.payzy.lk/fromwordpress/abc1234\"}}")));

        assertThrows(PayzyGatewayClient.GatewayException.class,
                () -> client.extractCheckoutUrl(mapper.readTree("{\"url\":\"https://app.payzy.lk/fromwordpress/e1\"}")));
        assertThrows(PayzyGatewayClient.GatewayException.class,
                () -> client.extractCheckoutUrl(mapper.readTree("{\"url\":\"https://evil.example/fromwordpress/m19pudp\"}")));
        assertThrows(PayzyGatewayClient.GatewayException.class,
                () -> client.extractCheckoutUrl(mapper.readTree("{\"status\":\"ok\"}")));
    }

    @Test void statusHostAllowlistPermitsApiPayzyLkForTestAndNeverSandboxForLive() {
        assertTrue(PayzyGatewayClient.isExpectedStatusHost("api.payzypay.xyz", "on"));
        assertTrue(PayzyGatewayClient.isExpectedStatusHost("api.payzy.lk", "on"));
        assertFalse(PayzyGatewayClient.isExpectedStatusHost("evil.example", "on"));

        assertTrue(PayzyGatewayClient.isExpectedStatusHost("api.payzy.lk", "off"));
        assertFalse(PayzyGatewayClient.isExpectedStatusHost("api.payzypay.xyz", "off"));
    }
}

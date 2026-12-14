package com.cosmetic.ecommerce.payzy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HexFormat;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

class PayzySignatureServiceTest {
    @Test void hmacSha256Base64MatchesPublishedRfc4231AlgorithmVector() {
        String signature = PayzySignatureService.sign("Hi There", "\u000b".repeat(20));
        assertEquals("b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7",
                HexFormat.of().formatHex(Base64.getDecoder().decode(signature)));
    }

    @Test void comparisonPrimitiveRejectsModifiedCanonicalDataAndMalformedSignature() {
        String signature = PayzySignatureService.sign("response_code=00,x_order_id=example", "test-secret");
        assertTrue(PayzySignatureService.matchesCanonical("response_code=00,x_order_id=example", "test-secret", signature));
        assertFalse(PayzySignatureService.matchesCanonical("response_code=05,x_order_id=example", "test-secret", signature));
        assertFalse(PayzySignatureService.matchesCanonical("response_code=00,x_order_id=other", "test-secret", signature));
        assertFalse(PayzySignatureService.matchesCanonical("response_code=00,x_order_id=example", "test-secret", "not-base64"));
    }

    @Test void candidateCanonicalizationKeepsFieldOrderUnicodeCommasAndEmptyValues() {
        Map<String, String> fields = new LinkedHashMap<>();
        PayzySignatureService.FIELD_ORDER.forEach(name -> fields.put(name, ""));
        fields.put("x_amount", "1234.00");
        fields.put("x_first_name", "\u0dc3\u0db8\u0db1\u0dca, A");
        fields.put("x_platform", "custom");
        fields.put("x_version", "1.0");
        fields.put("signed_field_names", String.join(",", PayzySignatureService.FIELD_ORDER));
        String canonical = PayzySignatureService.canonical(fields);
        assertTrue(canonical.startsWith("x_test_mode=,x_shopid=,x_amount=1234.00,x_order_id="));
        assertTrue(canonical.contains("x_first_name=\u0dc3\u0db8\u0db1\u0dca, A,x_last_name="));
        assertTrue(canonical.contains(",x_platform=custom,x_version1.0,signed_field_names="));
        assertEquals("signed_field_names=" + String.join(",", PayzySignatureService.FIELD_ORDER),
                canonical.substring(canonical.lastIndexOf("signed_field_names=")));
        assertNotEquals(PayzySignatureService.sign(canonical, "secret"),
                PayzySignatureService.sign(canonical, "different-secret"));
        assertTrue(new String(canonical.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8).contains("\u0dc3"));
        fields.remove("x_city");
        assertThrows(IllegalArgumentException.class, () -> PayzySignatureService.canonical(fields));
    }

    @Test void dtoUsesPublishedWireFieldNames() throws Exception {
        PayzyCheckoutRequest request = new PayzyCheckoutRequest("on", "1838", "100.00", "ref", "https://example.test",
                "A", "B", "", "address", "LK", "", "", "", "phone", "mail@example.test",
                "A", "B", "", "address", "LK", "", "", "", "400.00", "1.0", "custom", "fields", "signature");
        String json = new ObjectMapper().writeValueAsString(request);
        assertTrue(json.contains("\"x_test_mode\":\"on\""));
        assertTrue(json.contains("\"signed_field_names\":\"fields\""));
        assertFalse(json.contains("shopSecret"));
    }
}

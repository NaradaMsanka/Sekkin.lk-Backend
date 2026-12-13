package com.cosmetic.ecommerce.payzy;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayzyReturnControllerTest {
    private static final String SIGNATURE = Base64.getEncoder().encodeToString(new byte[32]);

    @Test void redirectIncludesOnlyInternalOrderIdAndNeverProviderClaims() {
        PayzyReturnService returns = mock(PayzyReturnService.class);
        PayzyProperties properties = mock(PayzyProperties.class);
        when(properties.getBrowserReturnUrl()).thenReturn("https://www.sekkin.lk/payment/payzy/return");
        when(returns.locateOrder("attempt-123", "00", SIGNATURE)).thenReturn(Optional.of(123L));
        PayzyPaymentService payments = mock(PayzyPaymentService.class);
        var controller = new PayzyPaymentController(payments, returns, properties);
        var response = controller.browserReturn(request("x_order_id=attempt-123&response_code=00&signature=" + SIGNATURE));
        assertEquals(HttpStatus.SEE_OTHER, response.getStatusCode());
        assertEquals("https://www.sekkin.lk/payment/payzy/return?orderId=123", response.getHeaders().getLocation().toString());
        assertEquals("no-referrer", response.getHeaders().getFirst("Referrer-Policy"));
        assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
        verify(payments).verifyReturn(123L);
    }

    @Test void missingAndDuplicateParametersAreRejected() {
        PayzyReturnService returns = mock(PayzyReturnService.class);
        var controller = new PayzyPaymentController(mock(PayzyPaymentService.class), returns, mock(PayzyProperties.class));
        String partial = "x_order_id=attempt-123&response_code=00";
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> controller.browserReturn(request(partial))).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> controller.browserReturn(request(partial + "&signature=" + SIGNATURE + "&response_code=05"))).getStatusCode());
        verifyNoInteractions(returns);
    }

    @Test void rawAndPercentEncodedBase64PlusArePreservedWithoutDoubleDecoding() {
        byte[] bytes = new byte[32]; java.util.Arrays.fill(bytes, (byte) 0xfb);
        String plusSignature = Base64.getEncoder().encodeToString(bytes);
        assertTrue(plusSignature.contains("+"));
        for (String rawSignature : new String[] {plusSignature, plusSignature.replace("+", "%2B")}) {
            var parsed = PayzyPaymentController.parseRawQuery("x_order_id=attempt-123&response_code=00&signature=" + rawSignature);
            assertEquals(plusSignature, parsed.get("signature").get(0));
        }
    }

    private MockHttpServletRequest request(String query) {
        var request = new MockHttpServletRequest("GET", "/api/payments/payzy/return");
        request.setQueryString(query);
        return request;
    }
}

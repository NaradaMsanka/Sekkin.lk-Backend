package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class PayzyConfigurationTest {
    private PayzyProperties configured() {
        var p = new PayzyProperties();
        ReflectionTestUtils.setField(p, "enabled", true);
        ReflectionTestUtils.setField(p, "checkoutEnabled", true);
        ReflectionTestUtils.setField(p, "shopId", "1838");
        ReflectionTestUtils.setField(p, "shopSecret", "synthetic-test-secret");
        ReflectionTestUtils.setField(p, "testMode", "on");
        ReflectionTestUtils.setField(p, "checkoutUrl", "https://api.payzypay.xyz/checkout/custom-checkout");
        ReflectionTestUtils.setField(p, "responseUrl", "https://api.sekkin.lk/api/payments/payzy/return");
        ReflectionTestUtils.setField(p, "browserReturnUrl", "https://www.sekkin.lk/payment/payzy/return");
        ReflectionTestUtils.setField(p, "checkoutAllowedHosts", "checkout.payzypay.xyz");
        ReflectionTestUtils.setField(p, "statusTestBaseUrl", "https://api.payzypay.xyz");
        ReflectionTestUtils.setField(p, "statusLiveBaseUrl", "https://api.payzy.lk");
        ReflectionTestUtils.setField(p, "statusAmountBasis", "UNCONFIRMED");
        return p;
    }

    @Test void availabilityReportsTheFirstBlockingSetting() {
        var p = configured();
        assertFalse(p.isAdminOnly());
        assertEquals(HostedCheckoutStatus.AVAILABLE, p.initiationStatus());
        ReflectionTestUtils.setField(p, "responseUrl", "http://example.test");
        assertEquals(HostedCheckoutStatus.INVALID_URLS, p.initiationStatus());
        ReflectionTestUtils.setField(p, "testMode", "off");
        assertEquals(HostedCheckoutStatus.LIVE_NOT_CONFIRMED, p.initiationStatus());
        ReflectionTestUtils.setField(p, "checkoutAllowedHosts", "");
        assertEquals(HostedCheckoutStatus.HOSTS_MISSING, p.initiationStatus());
        ReflectionTestUtils.setField(p, "testMode", "true");
        assertEquals(HostedCheckoutStatus.INVALID_MODE, p.initiationStatus());
        ReflectionTestUtils.setField(p, "shopSecret", " ");
        assertEquals(HostedCheckoutStatus.CREDENTIALS_MISSING, p.initiationStatus());
        ReflectionTestUtils.setField(p, "enabled", false);
        assertEquals(HostedCheckoutStatus.GATEWAY_DISABLED, p.initiationStatus());
        ReflectionTestUtils.setField(p, "checkoutEnabled", false);
        assertEquals(HostedCheckoutStatus.CHECKOUT_DISABLED, p.initiationStatus());
    }

    @Test void sandboxRequiresCorrectFixedOriginsAndHostedUrlAllowlist() {
        var p = configured();
        assertTrue(p.isConfiguredForInitiation());
        assertTrue(p.permitsCheckoutUrl(URI.create("https://checkout.payzypay.xyz/one")));
        assertFalse(p.permitsCheckoutUrl(URI.create("http://checkout.payzypay.xyz/one")));
        assertFalse(p.permitsCheckoutUrl(URI.create("https://checkout.payzypay.xyz.evil.test/one")));
        ReflectionTestUtils.setField(p, "statusTestBaseUrl", "https://api.payzy.lk");
        assertFalse(p.isConfiguredForInitiation());
        ReflectionTestUtils.setField(p, "checkoutUrl", "https://api.payzy.lk/checkout/custom-checkout");
        ReflectionTestUtils.setField(p, "checkoutAllowedHosts", "app.payzy.lk");
        assertTrue(p.isConfiguredForInitiation());
        assertTrue(p.permitsCheckoutUrl(URI.create("https://app.payzy.lk/fromwordpress/m19pudp")));
        ReflectionTestUtils.setField(p, "checkoutUrl", "https://untrusted.example/checkout/custom-checkout");
        ReflectionTestUtils.setField(p, "statusTestBaseUrl", "https://untrusted.example");
        assertFalse(p.isConfiguredForInitiation());
    }

    @Test void liveRequiresExplicitProviderConfirmationAndExactAmountBasis() {
        var p = configured();
        ReflectionTestUtils.setField(p, "testMode", "off");
        assertFalse(p.isConfiguredForInitiation());
        ReflectionTestUtils.setField(p, "liveCheckoutConfirmed", true);
        assertFalse(p.isConfiguredForInitiation());
        ReflectionTestUtils.setField(p, "statusAmountBasis", "CUSTOMER_TOTAL");
        assertFalse(p.isConfiguredForInitiation()); // The test checkout origin cannot be used for live mode.
        ReflectionTestUtils.setField(p, "checkoutUrl", "https://approved-live-payzy.example/checkout/custom-checkout");
        assertTrue(p.isConfiguredForInitiation());
        ReflectionTestUtils.setField(p, "enabled", false);
        assertFalse(p.isConfiguredForInitiation());
    }
}

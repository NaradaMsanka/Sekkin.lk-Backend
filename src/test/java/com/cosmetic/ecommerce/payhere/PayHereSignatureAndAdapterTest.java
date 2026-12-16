package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PayHereSignatureAndAdapterTest {

    @Test void checkoutHashAndWebhookSignatureMatchOfficialPayHereFormula() {
        String merchantId = "1211149";
        String secret = "synthetic-payhere-merchant-secret";
        String orderId = "SKPH-001";
        BigDecimal amount = new BigDecimal("2500.00");

        String hash = PayHereSignatureService.checkoutHash(merchantId, orderId, amount, "LKR", secret);
        assertEquals(32, hash.length());
        assertEquals(hash.toUpperCase(), hash);

        String expectedSecretHash = PayHereSignatureService.md5Upper(secret);
        assertEquals(PayHereSignatureService.md5Upper(merchantId + orderId + "2500.00LKR" + expectedSecretHash), hash);

        String sig = PayHereSignatureService.notificationSignature(merchantId, orderId, "2500.00", "LKR", "2", secret);
        assertTrue(PayHereSignatureService.verifyNotificationSignature(sig, merchantId, orderId, "2500.00", "LKR", "2", secret));
        assertTrue(PayHereSignatureService.verifyNotificationSignature(sig.toLowerCase(), merchantId, orderId, "2500.00", "LKR", "2", secret));
        assertFalse(PayHereSignatureService.verifyNotificationSignature(sig, merchantId, orderId, "2400.00", "LKR", "2", secret));
        assertFalse(PayHereSignatureService.verifyNotificationSignature(sig, merchantId, orderId, "2500.00", "LKR", "-2", secret));
        assertFalse(PayHereSignatureService.verifyNotificationSignature(sig, merchantId, orderId, "2500.00", "LKR", "2", "wrong-secret"));
        assertFalse(PayHereSignatureService.verifyNotificationSignature("", merchantId, orderId, "2500.00", "LKR", "2", secret));
    }

    @Test void adapterBuildsCompleteSignedPayloadWithoutLeakingSecret() {
        PayHereProperties props = configuredProperties(true);
        Order order = new Order();
        order.setId(45L);
        order.setCustomerName("Amaya Perera");
        order.setCustomerEmail("amaya@example.test");
        order.setCustomerPhone("0771234567");
        order.setShippingAddress("42 Galle Road, Colombo");

        PayHerePayment payment = new PayHerePayment();
        payment.setOrderId(45L);
        payment.setMerchantOrderId("SKPH-test-45");
        payment.setMerchantId("1211149");
        payment.setExpectedAmount(new BigDecimal("2900.00"));
        payment.setCurrency("LKR");

        PayHereCheckoutAdapter adapter = new PayHereCheckoutAdapter();
        Map<String, String> fields = adapter.buildFields(order, payment, "Colombo", props);

        assertEquals("1211149", fields.get("merchant_id"));
        assertEquals("https://www.sekkin.lk/payment/payhere/return?orderId=45", fields.get("return_url"));
        assertEquals("https://www.sekkin.lk/payment/payhere/cancel?orderId=45", fields.get("cancel_url"));
        assertEquals("https://api.sekkin.lk/api/payments/payhere/notify", fields.get("notify_url"));
        assertEquals("SKPH-test-45", fields.get("order_id"));
        assertEquals("Sekkin.lk Order #45", fields.get("items"));
        assertEquals("LKR", fields.get("currency"));
        assertEquals("2900.00", fields.get("amount"));
        assertEquals("Amaya", fields.get("first_name"));
        assertEquals("Perera", fields.get("last_name"));
        assertEquals("Colombo", fields.get("city"));
        assertEquals("Sri Lanka", fields.get("country"));
        assertEquals(PayHereSignatureService.checkoutHash("1211149", "SKPH-test-45",
                new BigDecimal("2900.00"), "LKR", "synthetic-secret"), fields.get("hash"));
        assertFalse(fields.toString().contains("synthetic-secret"));
    }

    @Test void adapterNormalizesMultilineAndLongAddressesForPayHereForm() {
        PayHereProperties props = configuredProperties(true);
        Order order = new Order();
        order.setId(46L);
        order.setCustomerName("Amaya");
        order.setCustomerEmail("amaya@example.test");
        order.setCustomerPhone("+94771234567");
        order.setShippingAddress("No. 12, Flower Road\r\nApartment 4B\nColombo 07");

        PayHerePayment payment = new PayHerePayment();
        payment.setOrderId(46L);
        payment.setMerchantOrderId("SKPH-test-46");
        payment.setMerchantId("1211149");
        payment.setExpectedAmount(new BigDecimal("1000.00"));
        payment.setCurrency("LKR");

        PayHereCheckoutAdapter adapter = new PayHereCheckoutAdapter();
        Map<String, String> fields = adapter.buildFields(order, payment, "Colombo", props);
        assertEquals("No. 12, Flower Road, Apartment 4B, Colombo 07", fields.get("address"));
        assertEquals("Amaya", fields.get("first_name"));
        assertEquals("Amaya", fields.get("last_name"));

        order.setShippingAddress("A".repeat(400));
        Map<String, String> longFields = adapter.buildFields(order, payment, "Colombo", props);
        assertEquals(255, longFields.get("address").length());
    }

    @Test void propertiesValidateHttpsAndSandboxVsLiveCheckoutUrls() {
        PayHereProperties sandbox = configuredProperties(true);
        assertTrue(sandbox.isConfiguredForInitiation());
        assertEquals(PayHereProperties.SANDBOX_CHECKOUT_URL, sandbox.getCheckoutUrl());

        PayHereProperties live = configuredProperties(false);
        assertTrue(live.isConfiguredForInitiation());
        assertEquals(PayHereProperties.LIVE_CHECKOUT_URL, live.getCheckoutUrl());

        // HTTP notify_url must always be rejected even in sandbox.
        ReflectionTestUtils.setField(sandbox, "notifyUrl", "http://api.sekkin.lk/api/payments/payhere/notify");
        assertFalse(sandbox.isConfiguredForInitiation());

        // HTTP localhost return/cancel URLs are allowed in sandbox only, never in live.
        ReflectionTestUtils.setField(sandbox, "notifyUrl", "https://api.sekkin.lk/api/payments/payhere/notify");
        ReflectionTestUtils.setField(sandbox, "returnUrl", "http://localhost:5173/payment/payhere/return");
        ReflectionTestUtils.setField(sandbox, "cancelUrl", "http://localhost:5173/payment/payhere/cancel");
        assertTrue(sandbox.isConfiguredForInitiation());

        ReflectionTestUtils.setField(live, "returnUrl", "http://localhost:5173/payment/payhere/return");
        assertFalse(live.isConfiguredForInitiation());
    }

    private static PayHereProperties configuredProperties(boolean sandbox) {
        PayHereProperties props = new PayHereProperties();
        ReflectionTestUtils.setField(props, "enabled", true);
        ReflectionTestUtils.setField(props, "checkoutEnabled", true);
        ReflectionTestUtils.setField(props, "sandbox", sandbox);
        ReflectionTestUtils.setField(props, "merchantId", "1211149");
        ReflectionTestUtils.setField(props, "merchantSecret", "synthetic-secret");
        ReflectionTestUtils.setField(props, "notifyUrl", "https://api.sekkin.lk/api/payments/payhere/notify");
        ReflectionTestUtils.setField(props, "returnUrl", "https://www.sekkin.lk/payment/payhere/return");
        ReflectionTestUtils.setField(props, "cancelUrl", "https://www.sekkin.lk/payment/payhere/cancel");
        return props;
    }
}

package com.cosmetic.ecommerce.payhere;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** Official PayHere Checkout API MD5 hash & webhook md5sig verification. */
public final class PayHereSignatureService {
    private PayHereSignatureService() {}

    public static String formatAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("PayHere amount must be positive");
        }
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        } catch (ArithmeticException invalid) {
            throw new IllegalArgumentException("PayHere amount must have at most two decimal places", invalid);
        }
    }

    /** hash = UPPER(MD5(merchant_id + order_id + amount_2dp + currency + UPPER(MD5(merchant_secret)))) */
    public static String checkoutHash(String merchantId, String orderId, BigDecimal amount,
                                      String currency, String merchantSecret) {
        if (merchantId == null || merchantId.isBlank() || orderId == null || orderId.isBlank()
                || currency == null || currency.isBlank() || merchantSecret == null || merchantSecret.isBlank()) {
            throw new IllegalArgumentException("Missing required PayHere hash parameters");
        }
        String secretHash = md5Upper(merchantSecret);
        return md5Upper(merchantId + orderId + formatAmount(amount) + currency + secretHash);
    }

    /** md5sig = UPPER(MD5(merchant_id + order_id + payhere_amount + payhere_currency + status_code + UPPER(MD5(merchant_secret)))) */
    public static String notificationSignature(String merchantId, String orderId, String payhereAmount,
                                               String payhereCurrency, String statusCode, String merchantSecret) {
        if (merchantId == null || orderId == null || payhereAmount == null
                || payhereCurrency == null || statusCode == null || merchantSecret == null || merchantSecret.isBlank()) {
            throw new IllegalArgumentException("Missing required PayHere signature parameters");
        }
        String secretHash = md5Upper(merchantSecret);
        return md5Upper(merchantId + orderId + payhereAmount + payhereCurrency + statusCode + secretHash);
    }

    public static boolean verifyNotificationSignature(String providedMd5Sig, String merchantId, String orderId,
                                                      String payhereAmount, String payhereCurrency,
                                                      String statusCode, String merchantSecret) {
        if (providedMd5Sig == null || providedMd5Sig.isBlank()) return false;
        try {
            String expected = notificationSignature(merchantId, orderId, payhereAmount, payhereCurrency, statusCode, merchantSecret);
            byte[] a = expected.getBytes(StandardCharsets.US_ASCII);
            byte[] b = providedMd5Sig.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(a, b);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static String md5Upper(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("MD5 unavailable", impossible);
        }
    }
}

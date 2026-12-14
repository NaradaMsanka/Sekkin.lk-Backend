package com.cosmetic.ecommerce.payzy;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Candidate canonicalization from the published field list, isolated pending a provider test vector. */
public final class PayzySignatureService {
    private PayzySignatureService() {}

    public static final List<String> FIELD_ORDER = List.of(
            "x_test_mode", "x_shopid", "x_amount", "x_order_id", "x_response_url",
            "x_first_name", "x_last_name", "x_company", "x_address", "x_country",
            "x_state", "x_city", "x_zip", "x_phone", "x_email",
            "x_ship_to_first_name", "x_ship_to_last_name", "x_ship_to_company",
            "x_ship_to_address", "x_ship_to_country", "x_ship_to_state", "x_ship_to_city",
            "x_ship_to_zip", "x_freight", "x_platform", "x_version", "signed_field_names");

    public static String canonical(Map<String, String> fields) {
        return FIELD_ORDER.stream().map(name -> {
            String value = fields.get(name);
            if (value == null) throw new IllegalArgumentException("Missing signed field: " + name);
            // Payzy's Custom Web verifier omits '=' after x_version (matches JS/Python/PHP in payzy.lk/dev-doc).
            return "x_version".equals(name) ? name + value : name + "=" + value;
        }).collect(java.util.stream.Collectors.joining(","));
    }

    public static String sign(String canonical, String secret) {
        if (secret == null || secret.isEmpty()) throw new IllegalArgumentException("Payzy secret is unavailable");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", impossible);
        }
    }

    /** Compares a supplied Base64 HMAC in constant time; callers must supply a confirmed canonical string. */
    public static boolean matchesCanonical(String canonical, String secret, String suppliedSignature) {
        if (suppliedSignature == null) return false;
        try {
            byte[] supplied = Base64.getDecoder().decode(suppliedSignature);
            return supplied.length == 32 && MessageDigest.isEqual(Base64.getDecoder().decode(sign(canonical, secret)), supplied);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}

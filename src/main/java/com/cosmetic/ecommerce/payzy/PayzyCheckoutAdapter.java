package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Candidate Custom Web serializer. A provider sandbox acceptance test is required before live use. */
@Component
public class PayzyCheckoutAdapter {
    private final ObjectMapper mapper;
    public PayzyCheckoutAdapter(ObjectMapper mapper) { this.mapper = mapper; }

    public record SignedRequest(Map<String, String> fields, String canonical, String signature, String json) {}

    public SignedRequest prepare(Order order, PayzyAmounts amounts, String reference, String city, String state,
                                 PayzyProperties properties) {
        if (amounts == null || amounts.customerTotal().signum() <= 0) throw bad("Payzy requires a positive order total");
        String[] names = required(order.getCustomerName(), "Full name", 160).split("\\s+", 2);
        if (names.length != 2 || names[1].isBlank()) throw bad("Payzy requires a first and last name");
        String address = required(order.getShippingAddress(), "Delivery address", 2000);
        String postal = required(order.getPostalCode(), "Postal code", 40);
        String phone = required(order.getCustomerPhone(), "Phone", 40);
        String email = required(order.getCustomerEmail(), "Email", 254);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Valid email required for Payzy");
        city = required(city, "City", 100);
        state = required(state, "Province or state", 100);
        String response = required(properties.getResponseUrl(), "Payzy return URL", 2000);
        try {
            if (!PayzyProperties.safeHttps(java.net.URI.create(response))) throw bad("Payzy return URL must be public HTTPS");
        } catch (IllegalArgumentException invalid) { throw bad("Payzy return URL is invalid"); }
        LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        fields.put("x_test_mode", properties.getTestMode());
        fields.put("x_shopid", properties.getShopId());
        // Live Payzy checkout bills only x_amount (does not add x_freight); send the full customer total.
        fields.put("x_amount", amounts.customerTotalWire());
        fields.put("x_order_id", reference);
        fields.put("x_response_url", response);
        fields.put("x_first_name", names[0]);
        fields.put("x_last_name", names[1]);
        fields.put("x_company", "");
        fields.put("x_address", address);
        fields.put("x_country", "Sri Lanka");
        fields.put("x_state", state);
        fields.put("x_city", city);
        fields.put("x_zip", postal);
        fields.put("x_phone", phone);
        fields.put("x_email", email);
        fields.put("x_ship_to_first_name", names[0]);
        fields.put("x_ship_to_last_name", names[1]);
        fields.put("x_ship_to_company", "");
        fields.put("x_ship_to_address", address);
        fields.put("x_ship_to_country", "Sri Lanka");
        fields.put("x_ship_to_state", state);
        fields.put("x_ship_to_city", city);
        fields.put("x_ship_to_zip", postal);
        fields.put("x_freight", amounts.xFreightWire());
        fields.put("x_platform", "custom");
        fields.put("x_version", "1.0");
        fields.put("signed_field_names", String.join(",", PayzySignatureService.FIELD_ORDER));
        String canonical = PayzySignatureService.canonical(fields);
        String signature = PayzySignatureService.sign(canonical, properties.getShopSecret());
        fields.put("signature", signature);
        try { return new SignedRequest(Map.copyOf(fields), canonical, signature, mapper.writeValueAsString(fields)); }
        catch (JsonProcessingException impossible) { throw new IllegalStateException("Cannot serialize Payzy request", impossible); }
    }

    private static String required(String value, String label, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max || value.chars().anyMatch(Character::isISOControl))
            throw bad(label + " is required for Payzy");
        return value.trim();
    }
    private static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, text); }
}

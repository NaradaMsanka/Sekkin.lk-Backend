package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Builds the server-signed Checkout API POST form payload for PayHere hosted checkout. */
@Component
public class PayHereCheckoutAdapter {

    public Map<String, String> buildFields(Order order, PayHerePayment payment, String city, PayHereProperties properties) {
        if (order == null || order.getId() == null || payment == null || payment.getExpectedAmount() == null
                || payment.getExpectedAmount().signum() <= 0) {
            throw bad("PayHere requires a valid positive order total");
        }
        String fullName = required(order.getCustomerName(), "Full name", 160);
        String[] parts = fullName.split("\\s+", 2);
        String firstName = parts[0];
        String lastName = parts.length == 2 && !parts[1].isBlank() ? parts[1] : parts[0];

        String email = required(order.getCustomerEmail(), "Email", 254);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Valid email required for PayHere");
        String phone = required(order.getCustomerPhone(), "Phone", 40);
        String address = sanitizeAddress(order.getShippingAddress());
        String resolvedCity = (city != null && !city.isBlank()) ? required(city, "City", 100) : extractCity(address);

        String amountFormatted = PayHereSignatureService.formatAmount(payment.getExpectedAmount());
        String hash = PayHereSignatureService.checkoutHash(
                payment.getMerchantId(),
                payment.getMerchantOrderId(),
                payment.getExpectedAmount(),
                payment.getCurrency(),
                properties.getMerchantSecret());

        LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        fields.put("merchant_id", payment.getMerchantId());
        fields.put("return_url", properties.getReturnUrl() + "?orderId=" + order.getId());
        fields.put("cancel_url", properties.getCancelUrl() + "?orderId=" + order.getId());
        fields.put("notify_url", properties.getNotifyUrl());
        fields.put("order_id", payment.getMerchantOrderId());
        fields.put("items", "Sekkin.lk Order #" + order.getId());
        fields.put("currency", payment.getCurrency());
        fields.put("amount", amountFormatted);
        fields.put("first_name", firstName);
        fields.put("last_name", lastName);
        fields.put("email", email);
        fields.put("phone", phone);
        fields.put("address", address);
        fields.put("city", resolvedCity);
        fields.put("country", "Sri Lanka");
        fields.put("hash", hash);
        return Map.copyOf(fields);
    }

    private static String extractCity(String address) {
        int comma = address.lastIndexOf(',');
        if (comma >= 0 && comma + 1 < address.length()) {
            String candidate = address.substring(comma + 1).trim();
            if (!candidate.isBlank() && candidate.length() <= 100 && candidate.chars().noneMatch(Character::isISOControl)) {
                return candidate;
            }
        }
        return "Colombo";
    }

    private static String sanitizeAddress(String value) {
        if (value == null || value.isBlank()) {
            throw bad("Delivery address is required for PayHere");
        }
        String singleLine = value.replaceAll("[\\r\\n]+", ", ").replaceAll("\\s{2,}", " ").trim();
        if (singleLine.isEmpty() || singleLine.chars().anyMatch(Character::isISOControl)) {
            throw bad("Delivery address is required for PayHere");
        }
        return singleLine.length() <= 255 ? singleLine : singleLine.substring(0, 255).trim();
    }

    private static String required(String value, String label, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max || value.chars().anyMatch(Character::isISOControl)) {
            throw bad(label + " is required for PayHere");
        }
        return value.trim();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

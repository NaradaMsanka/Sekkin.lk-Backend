package com.cosmetic.ecommerce.payzy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Fixed-origin, no-redirect Payzy transport. No browser input can choose the lookup URL. */
@Component
public class PayzyGatewayClient {
    private final PayzyProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public PayzyGatewayClient(PayzyProperties properties, ObjectMapper mapper) {
        this.properties = properties; this.mapper = mapper;
    }

    public record StatusRecord(boolean paid, String providerReference, BigDecimal reportedAmount,
                               OffsetDateTime providerCreatedAt) {}
    public static class GatewayException extends RuntimeException {
        public GatewayException(String message) { super(message); }
        public GatewayException(String message, Throwable cause) { super(message, cause); }
    }

    public URI createCheckout(String requestJson) {
        URI endpoint = URI.create(properties.getCheckoutUrl());
        if (!PayzyProperties.safeHttps(endpoint) || !"/checkout/custom-checkout".equals(endpoint.getPath()))
            throw new GatewayException("Payzy checkout endpoint is not configured safely");
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson)).build();
        JsonNode body = response(request);
        JsonNode direct = body.get("url");
        JsonNode nested = body.path("data").get("url");
        JsonNode urlNode = nested != null && nested.isTextual() ? nested : direct;
        if (urlNode == null || !urlNode.isTextual()) throw new GatewayException("Payzy checkout response has no URL");
        URI url;
        try { url = URI.create(urlNode.asText()); }
        catch (IllegalArgumentException invalid) { throw new GatewayException("Payzy checkout URL is malformed"); }
        if (!properties.permitsCheckoutUrl(url)) throw new GatewayException("Payzy checkout URL host is not approved");
        return url;
    }

    public List<StatusRecord> lookup(String reference, String storedTestMode) {
        if (reference == null || !reference.matches("[A-Za-z0-9_-]{12,100}"))
            throw new GatewayException("Invalid stored Payzy reference");
        String base;
        URI origin;
        try { base = properties.statusBaseFor(storedTestMode); origin = URI.create(base); }
        catch (RuntimeException invalid) { throw new GatewayException("Payzy status origin is invalid"); }
        String expectedHost = "on".equals(storedTestMode) ? "api.payzypay.xyz" : "api.payzy.lk";
        if (!PayzyProperties.safeHttps(origin) || !expectedHost.equalsIgnoreCase(origin.getHost())
                || origin.getRawQuery() != null || !("".equals(origin.getPath()) || "/".equals(origin.getPath())))
            throw new GatewayException("Payzy status origin does not match stored environment");
        URI endpoint = URI.create(origin.toASCIIString().replaceAll("/$", "")
                + "/sales-order/getIfPaidByOrderNo/" + reference);
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json").header("Cache-Control", "no-store")
                .GET().build();
        return parseStatus(response(request));
    }

    public static List<StatusRecord> parseStatus(JsonNode body) {
        if (body == null || !body.isArray() || body.size() > 200)
            throw new GatewayException("Payzy status response is not an array of bounded size");
        List<StatusRecord> records = new ArrayList<>();
        for (JsonNode item : body) {
            if (!item.isObject() || !item.path("paid_status").isTextual())
                throw new GatewayException("Payzy status record is malformed");
            String raw = item.path("paid_status").asText();
            if (!"True".equals(raw) && !"False".equals(raw))
                throw new GatewayException("Payzy paid_status is unknown");
            if ("False".equals(raw)) { records.add(new StatusRecord(false, null, null, null)); continue; }
            JsonNode ref = item.get("payzyOrderNumber");
            JsonNode amount = item.get("orderAmount");
            if (ref == null || !ref.isTextual() || ref.asText().isBlank() || ref.asText().length() > 160
                    || amount == null || !(amount.isTextual() || amount.isNumber()))
                throw new GatewayException("Payzy success record lacks reference or amount");
            BigDecimal money;
            try { money = new BigDecimal(amount.asText()).setScale(2, RoundingMode.UNNECESSARY); }
            catch (RuntimeException invalid) { throw new GatewayException("Payzy reported amount is invalid"); }
            if (money.signum() <= 0) throw new GatewayException("Payzy reported amount is invalid");
            OffsetDateTime created = null;
            JsonNode timestamp = item.get("createdAt");
            if (timestamp != null && !timestamp.isNull()) {
                try { created = OffsetDateTime.parse(timestamp.asText()); }
                catch (RuntimeException invalid) { throw new GatewayException("Payzy record timestamp is invalid"); }
            }
            records.add(new StatusRecord(true, ref.asText(), money, created));
        }
        return List.copyOf(records);
    }

    private JsonNode response(HttpRequest request) {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new GatewayException("Payzy returned HTTP " + response.statusCode());
            if (response.body().length() > 262144) throw new GatewayException("Payzy response is too large");
            JsonNode parsed = mapper.readTree(response.body());
            if (parsed == null) throw new GatewayException("Payzy response is empty");
            return parsed;
        } catch (GatewayException error) { throw error; }
        catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new GatewayException("Payzy request or response failed", error);
        }
    }
}

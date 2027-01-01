package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.cosmetic.ecommerce.dto.CartOrderRequestDTO;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;

@RestController
@RequestMapping("/api/payments/payzy")
public class PayzyPaymentController {
    private final PayzyPaymentService payments;
    private final PayzyReturnService returns;
    private final PayzyProperties properties;
    public PayzyPaymentController(PayzyPaymentService payments, PayzyReturnService returns, PayzyProperties properties) {
        this.payments = payments; this.returns = returns; this.properties = properties;
    }

    public record Availability(boolean available, String testMode, HostedCheckoutStatus reason, String access) {}
    public record Initiation(@NotNull @Min(1) Long orderId) {}

    @GetMapping("/availability")
    public ResponseEntity<Availability> availability(Authentication authentication) {
        HostedCheckoutStatus status = payments.availabilityFor(authentication);
        boolean available = status == HostedCheckoutStatus.AVAILABLE;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
                .body(new Availability(available, available ? properties.getTestMode() : null, available ? null : status,
                        HostedCheckoutStatus.ACCESS));
    }

    @PostMapping("/initiate")
    public ResponseEntity<Void> initiate(@jakarta.validation.Valid @RequestBody Initiation request, Principal principal) {
        payments.initiate(request.orderId(), principal.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/checkout/cart")
    public PayzyPaymentService.CheckoutStart checkoutCart(@RequestHeader("Idempotency-Key") String key,
            @jakarta.validation.Valid @RequestBody CartOrderRequestDTO request, Principal principal) {
        return payments.checkoutCart(key, request, principal.getName());
    }

    @PostMapping("/checkout/direct")
    public PayzyPaymentService.CheckoutStart checkoutDirect(@RequestHeader("Idempotency-Key") String key,
            @jakarta.validation.Valid @RequestBody DirectOrderRequestDTO request, Principal principal) {
        return payments.checkoutDirect(key, request, principal.getName());
    }

    @PostMapping("/orders/{orderId}/verify")
    public PayzyPaymentService.PaymentStatus verify(@PathVariable Long orderId, Principal principal) {
        return payments.verifyCustomer(orderId, principal.getName());
    }

    @GetMapping("/orders/{orderId}/status")
    public PayzyPaymentService.PaymentStatus status(@PathVariable Long orderId, Principal principal) {
        return payments.status(orderId, principal.getName());
    }

    /** Payzy's documented browser redirect is untrusted. Send only our order ID to React. */
    @GetMapping("/return")
    public ResponseEntity<Void> browserReturn(HttpServletRequest request) {
        return handleBrowserReturn(parseRawQuery(request.getQueryString()));
    }

    ResponseEntity<Void> handleBrowserReturn(Map<String, List<String>> query) {
        String reference = single(query, "x_order_id");
        String responseCode = single(query, "response_code");
        String signature = single(query, "signature");
        var orderId = returns.locateOrder(reference, responseCode, signature);
        if (orderId.isPresent() && "00".equals(responseCode)) payments.verifyReturn(orderId.get());
        String destination = properties.getBrowserReturnUrl();
        URI base = destination == null ? null : URI.create(destination);
        if (base == null || !"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null
                || base.getUserInfo() != null || base.getFragment() != null)
            throw new IllegalStateException("Payzy browser return URL must be HTTPS");
        URI location = URI.create(base.toASCIIString() + (base.getRawQuery() == null ? "?" : "&")
                + (orderId.isPresent() ? "orderId=" + orderId.get() : "unmatched=1"));
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(location)
                .header("Referrer-Policy", "no-referrer").cacheControl(CacheControl.noStore()).build();
    }

    /** Servlet query decoding turns a literal Base64 '+' into a space. Decode each value once, preserving '+'. */
    static Map<String, List<String>> parseRawQuery(String raw) {
        if (raw == null || raw.length() > 4096) throw invalidReturn();
        Map<String, List<String>> values = new HashMap<>();
        for (String pair : raw.split("&", -1)) {
            int equals = pair.indexOf('=');
            if (equals <= 0) throw invalidReturn();
            String name = pair.substring(0, equals);
            if (!List.of("x_order_id", "response_code", "signature").contains(name)) continue;
            try {
                String value = URLDecoder.decode(pair.substring(equals + 1).replace("+", "%2B"), StandardCharsets.UTF_8);
                values.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            } catch (IllegalArgumentException invalid) { throw invalidReturn(); }
        }
        return values;
    }

    private static String single(Map<String, List<String>> query, String name) {
        var values = query.get(name);
        if (values == null || values.size() != 1) throw invalidReturn();
        return values.get(0);
    }

    private static ResponseStatusException invalidReturn() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Payzy return parameters");
    }
}

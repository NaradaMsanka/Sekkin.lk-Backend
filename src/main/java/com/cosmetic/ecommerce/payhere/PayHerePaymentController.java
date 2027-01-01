package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import com.cosmetic.ecommerce.dto.CartOrderRequestDTO;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Map;

@RestController
@RequestMapping("/api/payments/payhere")
public class PayHerePaymentController {
    private final PayHerePaymentService payments;
    private final PayHereProperties properties;

    public PayHerePaymentController(PayHerePaymentService payments, PayHereProperties properties) {
        this.payments = payments;
        this.properties = properties;
    }

    public record Availability(boolean available, boolean sandbox, HostedCheckoutStatus reason, String access) {}

    @GetMapping("/availability")
    public ResponseEntity<Availability> availability(Authentication authentication) {
        HostedCheckoutStatus status = payments.availabilityFor(authentication);
        boolean available = status == HostedCheckoutStatus.AVAILABLE;
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
                .body(new Availability(available, available && properties.isSandbox(), available ? null : status,
                        HostedCheckoutStatus.ACCESS));
    }

    @PostMapping("/checkout/cart")
    public PayHerePaymentService.CheckoutStart checkoutCart(
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CartOrderRequestDTO request,
            Principal principal) {
        return payments.checkoutCart(key, request, principal.getName());
    }

    @PostMapping("/checkout/direct")
    public PayHerePaymentService.CheckoutStart checkoutDirect(
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody DirectOrderRequestDTO request,
            Principal principal) {
        return payments.checkoutDirect(key, request, principal.getName());
    }

    @GetMapping("/orders/{orderId}/status")
    public ResponseEntity<PayHerePaymentService.PaymentStatus> status(@PathVariable Long orderId, Principal principal) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payments.status(orderId, principal.getName()));
    }

    /** Public PayHere webhook (authenticated by MD5 md5sig, never by a customer JWT). */
    @PostMapping(value = "/notify", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Void> notifyPayment(@RequestParam Map<String, String> params) {
        payments.handleNotification(params);
        return ResponseEntity.ok().build();
    }
}

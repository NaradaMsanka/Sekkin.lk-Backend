package com.cosmetic.ecommerce.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BankTransferPaymentController {
    private final boolean checkoutEnabled;

    public BankTransferPaymentController(@Value("${app.checkout.enabled:false}") boolean checkoutEnabled) {
        this.checkoutEnabled = checkoutEnabled;
    }

    public record Availability(boolean available) {}

    @GetMapping("/api/payments/bank-transfer/availability")
    public ResponseEntity<Availability> availability() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Availability(checkoutEnabled));
    }
}

package com.cosmetic.ecommerce.controller;

import com.cosmetic.ecommerce.service.StoreSettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;

@RestController
public class StoreSettingsController {
    private final StoreSettingsService settings;

    public StoreSettingsController(StoreSettingsService settings) {
        this.settings = settings;
    }

    public record PublicDeliveryFee(boolean enabled, BigDecimal deliveryCharge) {}
    public record DeliveryFeeUpdate(@NotNull Boolean enabled) {}

    @GetMapping("/api/store/delivery-fee")
    public ResponseEntity<PublicDeliveryFee> getPublicDeliveryFee() {
        var current = settings.getDeliveryFeeSetting();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PublicDeliveryFee(current.enabled(), current.deliveryCharge()));
    }

    @GetMapping("/api/admin/settings/delivery-fee")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<StoreSettingsService.DeliveryFeeSetting> getAdminDeliveryFee() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(settings.getDeliveryFeeSetting());
    }

    @PutMapping("/api/admin/settings/delivery-fee")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<StoreSettingsService.DeliveryFeeSetting> updateDeliveryFee(
            @Valid @RequestBody DeliveryFeeUpdate request, Principal operator) {
        String actor = operator == null ? null : operator.getName();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(settings.setDeliveryFeeEnabled(Boolean.TRUE.equals(request.enabled()), actor));
    }
}

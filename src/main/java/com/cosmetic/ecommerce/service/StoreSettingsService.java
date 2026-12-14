package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.entity.StoreSetting;
import com.cosmetic.ecommerce.repository.StoreSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class StoreSettingsService {
    public static final String DELIVERY_FEE_KEY = "delivery_fee_enabled";

    private final StoreSettingRepository repository;

    public StoreSettingsService(StoreSettingRepository repository) {
        this.repository = repository;
    }

    public record DeliveryFeeSetting(boolean enabled, BigDecimal deliveryCharge, LocalDateTime updatedAt, String updatedBy) {}

    @Transactional(readOnly = true)
    public boolean isDeliveryFeeEnabled() {
        return repository.findById(DELIVERY_FEE_KEY).map(StoreSetting::isEnabled).orElse(true);
    }

    @Transactional(readOnly = true)
    public BigDecimal currentDeliveryCharge() {
        return isDeliveryFeeEnabled() ? OrderPricing.DELIVERY_CHARGE : OrderPricing.ZERO_DELIVERY_CHARGE;
    }

    @Transactional(readOnly = true)
    public DeliveryFeeSetting getDeliveryFeeSetting() {
        return repository.findById(DELIVERY_FEE_KEY)
                .map(this::toDto)
                .orElseGet(() -> new DeliveryFeeSetting(true, OrderPricing.DELIVERY_CHARGE, null, null));
    }

    @Transactional
    public DeliveryFeeSetting setDeliveryFeeEnabled(boolean enabled, String operator) {
        StoreSetting setting = repository.findById(DELIVERY_FEE_KEY)
                .orElseGet(() -> new StoreSetting(DELIVERY_FEE_KEY, enabled, null, null));
        setting.setEnabled(enabled);
        setting.setUpdatedAt(LocalDateTime.now());
        setting.setUpdatedBy(operator);
        return toDto(repository.save(setting));
    }

    private DeliveryFeeSetting toDto(StoreSetting setting) {
        BigDecimal charge = setting.isEnabled() ? OrderPricing.DELIVERY_CHARGE : OrderPricing.ZERO_DELIVERY_CHARGE;
        return new DeliveryFeeSetting(setting.isEnabled(), charge, setting.getUpdatedAt(), setting.getUpdatedBy());
    }
}

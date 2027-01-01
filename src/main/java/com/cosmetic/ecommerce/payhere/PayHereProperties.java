package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/** Runtime-only PayHere configuration. Never serialize or return this bean from an API. */
@Component
public class PayHereProperties {
    public static final String SANDBOX_CHECKOUT_URL = "https://sandbox.payhere.lk/pay/checkout";
    public static final String LIVE_CHECKOUT_URL = "https://www.payhere.lk/pay/checkout";

    @Value("${app.payhere.enabled:false}") private boolean enabled;
    @Value("${app.payhere.admin-only:false}") private boolean adminOnly;
    @Value("${app.payhere.sandbox:true}") private boolean sandbox = true;
    @Value("${app.payhere.merchant-id:}") private String merchantId;
    @Value("${app.payhere.merchant-secret:}") private String merchantSecret;
    @Value("${app.payhere.notify-url:}") private String notifyUrl;
    @Value("${app.payhere.return-url:https://www.sekkin.lk/payment/payhere/return}") private String returnUrl;
    @Value("${app.payhere.cancel-url:https://www.sekkin.lk/payment/payhere/cancel}") private String cancelUrl;
    @Value("${app.checkout.enabled:false}") private boolean checkoutEnabled;

    public boolean isEnabled() { return enabled; }
    public boolean isAdminOnly() { return adminOnly; }
    public boolean isSandbox() { return sandbox; }
    public String getMerchantId() { return merchantId == null ? "" : merchantId.trim(); }
    public String getMerchantSecret() { return merchantSecret == null ? "" : merchantSecret.trim(); }
    public String getNotifyUrl() { return notifyUrl == null ? "" : notifyUrl.trim(); }
    public String getReturnUrl() { return returnUrl == null ? "" : returnUrl.trim(); }
    public String getCancelUrl() { return cancelUrl == null ? "" : cancelUrl.trim(); }

    public String getCheckoutUrl() {
        return sandbox ? SANDBOX_CHECKOUT_URL : LIVE_CHECKOUT_URL;
    }

    public boolean isConfiguredForInitiation() {
        return initiationStatus() == HostedCheckoutStatus.AVAILABLE;
    }

    public HostedCheckoutStatus initiationStatus() {
        if (!checkoutEnabled) return HostedCheckoutStatus.CHECKOUT_DISABLED;
        if (!enabled) return HostedCheckoutStatus.GATEWAY_DISABLED;
        if (getMerchantId().isBlank() || getMerchantSecret().isBlank()) return HostedCheckoutStatus.CREDENTIALS_MISSING;
        try {
            URI notify = URI.create(getNotifyUrl());
            URI ret = URI.create(getReturnUrl());
            URI cancel = URI.create(getCancelUrl());
            if (!safeHttps(notify) || !"/api/payments/payhere/notify".equals(notify.getPath())
                    || notify.getRawQuery() != null
                    || !validBrowserUrl(ret, "/payment/payhere/return")
                    || !validBrowserUrl(cancel, "/payment/payhere/cancel")) return HostedCheckoutStatus.INVALID_URLS;
            return HostedCheckoutStatus.AVAILABLE;
        } catch (RuntimeException invalid) {
            return HostedCheckoutStatus.INVALID_URLS;
        }
    }

    public boolean isConfiguredForNotifications() {
        return !getMerchantId().isBlank() && !getMerchantSecret().isBlank();
    }

    private boolean validBrowserUrl(URI uri, String expectedPath) {
        if (uri == null || uri.getRawQuery() != null || uri.getFragment() != null
                || uri.getUserInfo() != null || !expectedPath.equals(uri.getPath())) return false;
        if (safeHttps(uri)) return true;
        return sandbox && "http".equalsIgnoreCase(uri.getScheme())
                && ("localhost".equalsIgnoreCase(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
    }

    public static boolean safeHttps(URI url) {
        return url != null && "https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null
                && url.getUserInfo() == null && url.getFragment() == null && url.getPort() == -1;
    }
}

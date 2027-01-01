package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Runtime-only merchant configuration. Never return this object from an API. */
@Component
public class PayzyProperties {
    @Value("${app.payzy.enabled:false}") private boolean enabled;
    @Value("${app.payzy.admin-only:false}") private boolean adminOnly;
    @Value("${app.payzy.shop-id:1838}") private String shopId;
    @Value("${app.payzy.shop-secret:}") private String shopSecret;
    @Value("${app.payzy.test-mode:on}") private String testMode;
    @Value("${app.payzy.checkout-url:https://api.payzypay.xyz/checkout/custom-checkout}") private String checkoutUrl;
    @Value("${app.payzy.response-url:}") private String responseUrl;
    @Value("${app.payzy.browser-return-url:https://www.sekkin.lk/payment/payzy/return}") private String browserReturnUrl;
    @Value("${app.payzy.status-test-base-url:https://api.payzypay.xyz}") private String statusTestBaseUrl;
    @Value("${app.payzy.status-live-base-url:https://api.payzy.lk}") private String statusLiveBaseUrl;
    @Value("${app.payzy.checkout-allowed-hosts:}") private String checkoutAllowedHosts;
    @Value("${app.payzy.status-amount-basis:UNCONFIRMED}") private String statusAmountBasis;
    @Value("${app.payzy.reconciliation-enabled:true}") private boolean reconciliationEnabled;
    @Value("${app.payzy.live-checkout-confirmed:false}") private boolean liveCheckoutConfirmed;
    @Value("${app.checkout.enabled:false}") private boolean checkoutEnabled;

    public boolean isEnabled() { return enabled; }
    public boolean isAdminOnly() { return adminOnly; }
    public String getShopId() { return shopId; }
    public String getShopSecret() { return shopSecret; }
    public String getTestMode() { return testMode; }
    public String getCheckoutUrl() { return checkoutUrl; }
    public String getResponseUrl() { return responseUrl; }
    public String getBrowserReturnUrl() { return browserReturnUrl; }
    public String getStatusTestBaseUrl() { return statusTestBaseUrl; }
    public String getStatusLiveBaseUrl() { return statusLiveBaseUrl; }
    public String statusBaseFor(String storedTestMode) {
        if ("on".equals(storedTestMode)) return statusTestBaseUrl;
        if ("off".equals(storedTestMode)) return statusLiveBaseUrl;
        throw new IllegalArgumentException("Unknown Payzy attempt environment");
    }
    public String getCheckoutAllowedHosts() { return checkoutAllowedHosts; }
    public String getStatusAmountBasis() { return statusAmountBasis; }
    public boolean isReconciliationEnabled() { return reconciliationEnabled; }

    public boolean isConfiguredForInitiation() {
        return initiationStatus() == HostedCheckoutStatus.AVAILABLE;
    }

    public HostedCheckoutStatus initiationStatus() {
        if (!checkoutEnabled) return HostedCheckoutStatus.CHECKOUT_DISABLED;
        if (!enabled) return HostedCheckoutStatus.GATEWAY_DISABLED;
        if (shopId == null || shopId.isBlank() || shopSecret == null || shopSecret.isBlank())
            return HostedCheckoutStatus.CREDENTIALS_MISSING;
        if (!("on".equals(testMode) || "off".equals(testMode))) return HostedCheckoutStatus.INVALID_MODE;
        if (checkoutAllowedHosts == null || checkoutAllowedHosts.isBlank()) return HostedCheckoutStatus.HOSTS_MISSING;
        if ("off".equals(testMode) && (!liveCheckoutConfirmed || !"CUSTOMER_TOTAL".equals(statusAmountBasis)))
            return HostedCheckoutStatus.LIVE_NOT_CONFIRMED;
        try {
            java.net.URI checkout = java.net.URI.create(checkoutUrl);
            java.net.URI status = java.net.URI.create(statusBaseFor(testMode));
            java.net.URI response = java.net.URI.create(responseUrl);
            java.net.URI browser = java.net.URI.create(browserReturnUrl);
            if (!safeHttps(checkout) || !safeHttps(status) || !safeHttps(response) || !safeHttps(browser)
                    || !"/checkout/custom-checkout".equals(checkout.getPath())
                    || checkout.getRawQuery() != null || status.getRawQuery() != null || response.getRawQuery() != null
                    || !"/api/payments/payzy/return".equals(response.getPath())
                    || !"/payment/payzy/return".equals(browser.getPath())
                    || !"".equals(status.getPath()) && !"/".equals(status.getPath())) return HostedCheckoutStatus.INVALID_URLS;
            boolean validOrigins = "on".equals(testMode)
                    ? ("api.payzypay.xyz".equalsIgnoreCase(checkout.getHost())
                        || "api.payzy.lk".equalsIgnoreCase(checkout.getHost()))
                        && checkout.getHost().equalsIgnoreCase(status.getHost())
                    : !"api.payzypay.xyz".equalsIgnoreCase(checkout.getHost())
                        && "api.payzy.lk".equalsIgnoreCase(status.getHost());
            return validOrigins ? HostedCheckoutStatus.AVAILABLE : HostedCheckoutStatus.INVALID_URLS;
        } catch (RuntimeException invalid) { return HostedCheckoutStatus.INVALID_URLS; }
    }

    public boolean permitsCheckoutUrl(java.net.URI url) {
        if (!safeHttps(url) || url.getRawQuery() == null && url.getPath() == null) return false;
        for (String allowed : checkoutAllowedHosts.split(","))
            if (url.getHost().equalsIgnoreCase(allowed.trim())) return true;
        return false;
    }

    public static boolean safeHttps(java.net.URI url) {
        return url != null && "https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null
                && url.getUserInfo() == null && url.getFragment() == null && url.getPort() == -1;
    }
}

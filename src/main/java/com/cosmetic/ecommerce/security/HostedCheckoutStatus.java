package com.cosmetic.ecommerce.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;

/** Safe response codes only. Never include merchant settings or account data. */
public enum HostedCheckoutStatus {
    AVAILABLE, SIGN_IN_REQUIRED, UNAVAILABLE,
    CHECKOUT_DISABLED, GATEWAY_DISABLED, CREDENTIALS_MISSING, INVALID_URLS,
    INVALID_MODE, HOSTS_MISSING, LIVE_NOT_CONFIRMED;

    public static final String ACCESS = "ALL_SIGNED_IN_USERS";

    public static boolean signedIn(Authentication account) {
        return account != null && account.isAuthenticated() && !(account instanceof AnonymousAuthenticationToken);
    }

    public static HostedCheckoutStatus forAccount(Authentication account, HostedCheckoutStatus configuration) {
        if (!signedIn(account)) return SIGN_IN_REQUIRED;
        if (configuration == AVAILABLE) return AVAILABLE;
        // Only diagnostics depend on the role. Checkout eligibility is identical for all accounts.
        if (account.getAuthorities().stream().anyMatch(a -> "ADMIN".equals(a.getAuthority()))) return configuration;
        return UNAVAILABLE;
    }
}

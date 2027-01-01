package com.cosmetic.ecommerce.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;

/** Safe response codes only. Never include merchant settings or account data. */
public enum HostedCheckoutStatus {
    AVAILABLE, SIGN_IN_REQUIRED, ADMIN_ONLY, UNAVAILABLE,
    CHECKOUT_DISABLED, GATEWAY_DISABLED, CREDENTIALS_MISSING, INVALID_URLS,
    INVALID_MODE, HOSTS_MISSING, LIVE_NOT_CONFIRMED;

    public static boolean signedIn(Authentication account) {
        return account != null && account.isAuthenticated() && !(account instanceof AnonymousAuthenticationToken);
    }

    public static boolean permitted(Authentication account, boolean adminOnly) {
        return forAccount(account, adminOnly, AVAILABLE) == AVAILABLE;
    }

    public static HostedCheckoutStatus forAccount(Authentication account, boolean adminOnly,
                                                  HostedCheckoutStatus configuration) {
        if (!signedIn(account)) return SIGN_IN_REQUIRED;
        if (account.getAuthorities().stream().anyMatch(a -> "ADMIN".equals(a.getAuthority()))) return configuration;
        if (adminOnly) return ADMIN_ONLY;
        // Keep the reason for a configuration failure private even during a customer rollout.
        return configuration == AVAILABLE ? AVAILABLE : UNAVAILABLE;
    }
}

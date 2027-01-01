package com.cosmetic.ecommerce.config;

import com.cosmetic.ecommerce.payhere.PayHereProperties;
import com.cosmetic.ecommerce.payzy.PayzyProperties;
import com.cosmetic.ecommerce.security.HostedCheckoutStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Report the running process's configuration without exposing credentials or requesting a payment. */
@Component
public class HostedCheckoutStartup {
    private static final Logger log = LoggerFactory.getLogger(HostedCheckoutStartup.class);
    private final PayHereProperties payHere;
    private final PayzyProperties payzy;

    public HostedCheckoutStartup(PayHereProperties payHere, PayzyProperties payzy) {
        this.payHere = payHere;
        this.payzy = payzy;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        log.info("Hosted checkout access={} PayHere={} mode={} Payzy={} mode={}",
                HostedCheckoutStatus.ACCESS, payHere.initiationStatus(), payHere.isSandbox() ? "sandbox" : "live",
                payzy.initiationStatus(), switch (payzy.getTestMode()) {
                    case "on" -> "sandbox";
                    case "off" -> "live";
                    default -> "invalid";
                });
    }
}

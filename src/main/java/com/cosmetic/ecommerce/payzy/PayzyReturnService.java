package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.Optional;

/**
 * An untrusted browser return can locate an attempt for display only. The published
 * return signing examples disagree, so this class must not change payment state.
 */
@Service
public class PayzyReturnService {
    private final PaymentTransactionRepository transactions;
    private final OrderRepository orders;

    public PayzyReturnService(PaymentTransactionRepository transactions, OrderRepository orders) {
        this.transactions = transactions;
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public Optional<Long> locateOrder(String reference, String responseCode, String signature) {
        if (reference == null || reference.isBlank() || reference.length() > 100 || hasControl(reference)
                || responseCode == null || responseCode.isBlank() || responseCode.length() > 32 || hasControl(responseCode)
                || signature == null || signature.isBlank() || signature.length() > 256 || hasControl(signature)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Payzy return parameters");
        }
        try {
            if (Base64.getDecoder().decode(signature).length != 32) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Payzy return signature format");
        }

        // Format validation is not authentication. Never use responseCode to set PAID or FAILED.
        Optional<PaymentTransaction> found = transactions.findByPaymentReference(reference);
        if (found.isEmpty()) return Optional.empty();
        PaymentTransaction attempt = found.get();
        Optional<Order> maybeOrder = orders.findById(attempt.getOrderId());
        if (maybeOrder.isEmpty()) return Optional.empty();
        Order order = maybeOrder.get();
        if (!"PAYZY".equals(attempt.getProvider()) || !"PAYZY".equals(attempt.getPaymentMethod())
                || !"PAYZY".equals(order.getPaymentMethod()) || !"LKR".equals(attempt.getCurrency())
                || attempt.getExpectedAmount() == null) {
            return Optional.empty();
        }
        try {
            if (attempt.getExpectedAmount().compareTo(PayzyAmounts.fromStoredOrder(order).customerTotal()) != 0)
                return Optional.empty();
        } catch (IllegalArgumentException invalidStoredAmounts) {
            return Optional.empty();
        }
        return Optional.of(order.getId());
    }

    private static boolean hasControl(String value) {
        return value.chars().anyMatch(Character::isISOControl);
    }
}

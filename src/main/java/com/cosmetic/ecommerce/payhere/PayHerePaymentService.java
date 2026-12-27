package com.cosmetic.ecommerce.payhere;

import com.cosmetic.ecommerce.dto.CartOrderRequestDTO;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PayHerePaymentRepository;
import com.cosmetic.ecommerce.service.CartService;
import com.cosmetic.ecommerce.service.OrderPlacementService;
import com.cosmetic.ecommerce.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/** Manages PayHere hosted checkout initiation and authenticated webhook notification processing. */
@Service
public class PayHerePaymentService {
    private static final Logger log = LoggerFactory.getLogger(PayHerePaymentService.class);

    private final PayHereProperties properties;
    private final OrderService orders;
    private final OrderPlacementService placement;
    private final PayHerePaymentRepository payments;
    private final OrderRepository orderRepository;
    private final CartService carts;
    private final PayHereCheckoutAdapter adapter;
    private final TransactionTemplate database;

    public PayHerePaymentService(PayHereProperties properties, OrderService orders, OrderPlacementService placement,
                                 PayHerePaymentRepository payments, OrderRepository orderRepository,
                                 CartService carts, PayHereCheckoutAdapter adapter,
                                 PlatformTransactionManager manager) {
        this.properties = properties;
        this.orders = orders;
        this.placement = placement;
        this.payments = payments;
        this.orderRepository = orderRepository;
        this.carts = carts;
        this.adapter = adapter;
        this.database = new TransactionTemplate(manager);
        this.database.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record CheckoutStart(Long orderId, String paymentReference, String paymentStatus,
                                boolean sandbox, String checkoutUrl, Map<String, String> fields) {}

    public record PaymentStatus(Long orderId, String paymentReference, String expectedAmount, String currency,
                                String paymentStatus, boolean sandbox, String payherePaymentId,
                                String payhereMethod, LocalDateTime createdAt, LocalDateTime verifiedAt,
                                LocalDateTime lastNotifiedAt, String verificationIssue) {}

    public boolean isAvailable() {
        return properties.isConfiguredForInitiation();
    }

    public boolean isAvailableFor(Authentication authentication) {
        return isAvailable() && isAuthenticatedAccount(authentication)
                && (!properties.isAdminOnly() || hasAdminAuthority(authentication));
    }

    public CheckoutStart checkoutCart(String key, CartOrderRequestDTO request, String email) {
        requireAvailable(email);
        Order order = placement.placeCartPayHere(key, request, email, placed -> createAttempt(placed, true));
        return buildCheckoutStart(order.getId(), email, request.getCity());
    }

    public CheckoutStart checkoutDirect(String key, DirectOrderRequestDTO request, String email) {
        requireAvailable(email);
        Order order = placement.placeDirectPayHere(key, request, email, placed -> createAttempt(placed, false));
        return buildCheckoutStart(order.getId(), email, request.getCity());
    }

    public PaymentStatus status(Long orderId, String email) {
        if (orderId == null || orderId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid order ID required");
        }
        Order order = orders.getOrderById(orderId, email);
        if (!"PAYHERE".equals(order.getPaymentMethod())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "PayHere payment not found");
        }
        PayHerePayment payment = payments.findByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PayHere payment not found"));
        return toStatus(payment);
    }

    /**
     * Handles PayHere's server-to-server form-encoded POST notification (`notify_url`).
     * Authenticated solely by PayHere's MD5 signature (`md5sig`).
     */
    public void handleNotification(Map<String, String> params) {
        if (!properties.isConfiguredForNotifications()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PayHere notification verification is unavailable");
        }
        if (params == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Notification payload is required");
        }
        String merchantId = trim(params.get("merchant_id"));
        String merchantOrderId = trim(params.get("order_id"));
        String payhereAmountRaw = trim(params.get("payhere_amount"));
        String payhereCurrency = trim(params.get("payhere_currency"));
        String statusCodeRaw = trim(params.get("status_code"));
        String md5sig = trim(params.get("md5sig"));
        String payherePaymentId = trim(params.get("payment_id"));
        String method = truncate(trim(params.get("method")), 64);
        String statusMessage = truncate(trim(params.get("status_message")), 255);

        if (merchantId == null || merchantOrderId == null || payhereAmountRaw == null
                || payhereCurrency == null || statusCodeRaw == null || md5sig == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incomplete PayHere notification");
        }
        if (!properties.getMerchantId().equals(merchantId)
                || !PayHereSignatureService.verifyNotificationSignature(
                        md5sig, merchantId, merchantOrderId, payhereAmountRaw, payhereCurrency, statusCodeRaw,
                        properties.getMerchantSecret())) {
            log.warn("Rejected PayHere notification with invalid signature or merchant for reference {}", merchantOrderId);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid PayHere notification signature");
        }

        final int statusCode;
        final BigDecimal reportedAmount;
        try {
            statusCode = Integer.parseInt(statusCodeRaw);
            reportedAmount = new BigDecimal(payhereAmountRaw).setScale(2, RoundingMode.UNNECESSARY);
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed PayHere amount or status code");
        }

        Long paidOrderId = database.execute(tx -> applyNotification(
                merchantId, merchantOrderId, reportedAmount, payhereCurrency, statusCode,
                payherePaymentId, method, statusMessage));

        if (paidOrderId != null) {
            cleanupCartIfPaid(paidOrderId);
        }
    }

    private void createAttempt(Order order, boolean cartCheckout) {
        if (order.getTotalAmount() == null || !Double.isFinite(order.getTotalAmount()) || order.getTotalAmount() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PayHere requires a positive order total");
        }
        BigDecimal total = BigDecimal.valueOf(order.getTotalAmount()).setScale(2, RoundingMode.HALF_UP);
        PayHerePayment payment = new PayHerePayment();
        payment.setOrderId(order.getId());
        payment.setMerchantOrderId("SKPH-" + UUID.randomUUID());
        payment.setMerchantId(properties.getMerchantId());
        payment.setSandbox(properties.isSandbox());
        payment.setExpectedAmount(total);
        payment.setCurrency("LKR");
        payment.setPaymentStatus("PENDING");
        payment.setCartCheckout(cartCheckout);
        payments.saveAndFlush(payment);
    }

    private CheckoutStart buildCheckoutStart(Long orderId, String email, String city) {
        Order order = orders.getOrderById(orderId, email);
        PayHerePayment payment = payments.findByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "PayHere attempt is unavailable"));
        if (!"PENDING".equals(payment.getPaymentStatus())) {
            return new CheckoutStart(orderId, payment.getMerchantOrderId(), payment.getPaymentStatus(),
                    payment.isSandbox(), null, Map.of());
        }
        if (payment.isSandbox() == properties.isSandbox() && payment.getLastNotifiedAt() == null
                && !properties.getMerchantId().equals(payment.getMerchantId())) {
            payment = database.execute(tx -> {
                PayHerePayment locked = payments.findByOrderIdForUpdate(orderId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "PayHere attempt is unavailable"));
                if ("PENDING".equals(locked.getPaymentStatus()) && locked.getLastNotifiedAt() == null
                        && locked.isSandbox() == properties.isSandbox()
                        && !properties.getMerchantId().equals(locked.getMerchantId())) {
                    locked.setMerchantId(properties.getMerchantId());
                    payments.save(locked);
                }
                return locked;
            });
        }
        Map<String, String> fields = adapter.buildFields(order, payment, city, properties);
        return new CheckoutStart(orderId, payment.getMerchantOrderId(), payment.getPaymentStatus(),
                payment.isSandbox(), properties.getCheckoutUrl(), fields);
    }

    private Long applyNotification(String merchantId, String merchantOrderId, BigDecimal reportedAmount,
                                   String reportedCurrency, int statusCode, String payherePaymentId,
                                   String method, String statusMessage) {
        // Match cart cleanup's order -> payment lock order. Read only the scalar ID before locking.
        Long orderId = payments.findOrderIdByMerchantOrderId(merchantOrderId).orElse(null);
        if (orderId == null) {
            log.warn("Ignoring verified PayHere notification for unknown order reference {}", merchantOrderId);
            return null;
        }
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        PayHerePayment payment = payments.findByMerchantOrderIdForUpdate(merchantOrderId).orElse(null);
        if (payment == null) return null;
        if (order == null || !"PAYHERE".equals(order.getPaymentMethod())) {
            log.warn("Ignoring PayHere notification for non-PayHere order {}", payment.getOrderId());
            return null;
        }

        LocalDateTime now = utcNow();
        payment.setLastNotifiedAt(now);

        // An older success, failure or pending notification cannot resolve a recorded chargeback.
        if ("CHARGEDBACK".equals(payment.getPaymentStatus())) {
            payments.save(payment);
            return null;
        }

        // Chargeback (-3) must always be recorded even after PAID.
        if (statusCode == -3) {
            if (!payment.getMerchantId().equals(merchantId) || !payment.getCurrency().equalsIgnoreCase(reportedCurrency)
                    || reportedAmount.compareTo(payment.getExpectedAmount()) != 0
                    || payherePaymentId == null || payherePaymentId.length() > 160
                    || (payment.getPayherePaymentId() != null && !payment.getPayherePaymentId().equals(payherePaymentId))) {
                flagReview(order, payment, "CHARGEBACK_DETAILS_MISMATCH");
                return null;
            }
            PayHerePayment existingOwner = payments.findByPayherePaymentId(payherePaymentId).orElse(null);
            if (existingOwner != null && !existingOwner.getId().equals(payment.getId())) {
                flagReview(order, payment, "CROSS_ORDER_PROVIDER_REFERENCE");
                return null;
            }
            if (payment.isSandbox()) {
                flagReview(order, payment, "SANDBOX_PAYMENT_NO_FULFILLMENT");
                return null;
            }
            payment.setPayherePaymentId(payherePaymentId);
            payment.setPayhereStatusCode(-3);
            payment.setPaymentStatus("CHARGEDBACK");
            payment.setVerificationIssue("CHARGEDBACK");
            order.setPaymentStatus("CHARGEDBACK");
            payments.save(payment);
            orderRepository.save(order);
            return null;
        }

        // Never downgrade a verified PAID payment on duplicate/out-of-order pending/cancel/fail webhooks.
        if ("PAID".equals(payment.getPaymentStatus())) {
            if (statusCode == 2 && payherePaymentId != null && payment.getPayherePaymentId() != null
                    && !payment.getPayherePaymentId().equals(payherePaymentId)) {
                payment.setVerificationIssue("MULTIPLE_SUCCESSES");
            }
            payments.save(payment);
            return payment.getOrderId();
        }

        if (method != null) payment.setPayhereMethod(method);
        if (statusMessage != null) payment.setPayhereStatusMessage(statusMessage);

        if (statusCode == 0) {
            payment.setPayhereStatusCode(0);
            payments.save(payment);
            return null;
        }

        if (statusCode == -1 || statusCode == -2) {
            if ("PENDING".equals(payment.getPaymentStatus())) {
                String next = statusCode == -1 ? "CANCELLED" : "FAILED";
                payment.setPayhereStatusCode(statusCode);
                payment.setPaymentStatus(next);
                order.setPaymentStatus(next);
                payments.save(payment);
                orderRepository.save(order);
            }
            return null;
        }

        if (statusCode != 2) {
            flagReview(order, payment, "UNSUPPORTED_STATUS_CODE");
            return null;
        }

        // status_code == 2 (Verified Payment Success)
        payment.setPayhereStatusCode(2);
        payment.setReportedAmount(reportedAmount);
        payment.setReportedCurrency(truncate(reportedCurrency, 16));

        if (payherePaymentId == null || payherePaymentId.length() > 160) {
            flagReview(order, payment, "MISSING_PROVIDER_PAYMENT_ID");
            return null;
        }
        PayHerePayment existingOwner = payments.findByPayherePaymentId(payherePaymentId).orElse(null);
        if (existingOwner != null && !existingOwner.getId().equals(payment.getId())) {
            flagReview(order, payment, "CROSS_ORDER_PROVIDER_REFERENCE");
            return null;
        }
        payment.setPayherePaymentId(payherePaymentId);

        if (!payment.getMerchantId().equals(merchantId)) {
            flagReview(order, payment, "MERCHANT_MISMATCH");
            return null;
        }
        if (!payment.getCurrency().equalsIgnoreCase(reportedCurrency)) {
            flagReview(order, payment, "CURRENCY_MISMATCH");
            return null;
        }
        if (reportedAmount.compareTo(payment.getExpectedAmount()) != 0) {
            flagReview(order, payment, "AMOUNT_MISMATCH");
            return null;
        }
        if (payment.isSandbox()) {
            flagReview(order, payment, "SANDBOX_PAYMENT_NO_FULFILLMENT");
            return null;
        }
        if ("CANCELLED".equals(order.getStatus()) || !Boolean.TRUE.equals(order.getInventoryReserved())) {
            flagReview(order, payment, "LATE_PAYMENT_AFTER_CANCELLATION");
            return null;
        }

        payment.setPaymentStatus("PAID");
        payment.setVerifiedAt(now);
        payment.setVerificationIssue(null);
        order.setPaymentStatus("PAID");
        payments.save(payment);
        orderRepository.save(order);
        return payment.getOrderId();
    }

    private void flagReview(Order order, PayHerePayment payment, String issue) {
        if (!"CHARGEDBACK".equals(payment.getPaymentStatus())) payment.setVerificationIssue(issue);
        if (!Set.of("PAID", "CHARGEDBACK").contains(payment.getPaymentStatus())) {
            payment.setPaymentStatus("REVIEW");
            order.setPaymentStatus("REVIEW");
        }
        payments.save(payment);
        orderRepository.save(order);
    }

    private void cleanupCartIfPaid(Long orderId) {
        PayHerePayment pending = payments.findByOrderId(orderId).orElse(null);
        if (pending == null || !"PAID".equals(pending.getPaymentStatus())
                || !pending.isCartCheckout() || pending.getCartClearedAt() != null) return;
        try {
            database.executeWithoutResult(tx -> {
                Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow();
                PayHerePayment payment = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if (!"PAID".equals(payment.getPaymentStatus()) || !payment.isCartCheckout() || payment.getCartClearedAt() != null) return;
                if (order.getUser() == null) throw new IllegalStateException("PayHere cart order has no account");
                Map<Long, Integer> quantities = new HashMap<>();
                for (OrderItem item : order.getOrderItems()) {
                    quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
                }
                carts.removePurchasedQuantities(order.getUser().getEmail(), quantities);
                payment.setCartClearedAt(utcNow());
                if ("CART_CLEANUP_FAILED".equals(payment.getVerificationIssue())) payment.setVerificationIssue(null);
                payments.save(payment);
            });
        } catch (RuntimeException failed) {
            log.warn("PayHere cart cleanup failed for order {}: {}", orderId, failed.getMessage());
            database.executeWithoutResult(tx -> {
                PayHerePayment payment = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if ("PAID".equals(payment.getPaymentStatus()) && payment.isCartCheckout() && payment.getCartClearedAt() == null) {
                    if (payment.getVerificationIssue() == null) payment.setVerificationIssue("CART_CLEANUP_FAILED");
                    payments.save(payment);
                }
            });
        }
    }

    private PaymentStatus toStatus(PayHerePayment payment) {
        return new PaymentStatus(
                payment.getOrderId(),
                payment.getMerchantOrderId(),
                payment.getExpectedAmount().toPlainString(),
                payment.getCurrency(),
                payment.getPaymentStatus(),
                payment.isSandbox(),
                payment.getPayherePaymentId(),
                payment.getPayhereMethod(),
                payment.getCreatedAt(),
                payment.getVerifiedAt(),
                payment.getLastNotifiedAt(),
                payment.getVerificationIssue());
    }

    private void requireAvailable(String email) {
        if (!isAvailable()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "PayHere checkout is unavailable. Please choose another payment method.");
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticatedAccount(authentication)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (!authentication.getName().equals(email) || !isAvailableFor(authentication)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "PayHere checkout is unavailable for this account");
        }
    }

    private static boolean isAuthenticatedAccount(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean hasAdminAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(authority -> "ADMIN".equals(authority.getAuthority()));
    }

    private static LocalDateTime utcNow() { return LocalDateTime.now(ZoneOffset.UTC); }

    private static String trim(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}

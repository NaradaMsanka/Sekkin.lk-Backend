package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.dto.CartOrderRequestDTO;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.*;
import com.cosmetic.ecommerce.repository.*;
import com.cosmetic.ecommerce.service.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One durable attempt per order. Provider requests are outside database transactions. */
@Service
public class PayzyPaymentService {
    private static final Logger log = LoggerFactory.getLogger(PayzyPaymentService.class);
    private final PayzyProperties properties;
    private final OrderService orders;
    private final OrderPlacementService placement;
    private final PaymentTransactionRepository payments;
    private final PaymentObservationRepository observations;
    private final OrderRepository orderRepository;
    private final CartService carts;
    private final PayzyCheckoutAdapter adapter;
    private final PayzyGatewayClient gateway;
    private final TransactionTemplate database;

    @Autowired
    public PayzyPaymentService(PayzyProperties properties, OrderService orders, OrderPlacementService placement,
            PaymentTransactionRepository payments, PaymentObservationRepository observations,
            OrderRepository orderRepository, CartService carts, PayzyCheckoutAdapter adapter,
            PayzyGatewayClient gateway, PlatformTransactionManager manager) {
        this.properties = properties; this.orders = orders; this.placement = placement;
        this.payments = payments; this.observations = observations; this.orderRepository = orderRepository;
        this.carts = carts; this.adapter = adapter; this.gateway = gateway;
        database = new TransactionTemplate(manager);
        database.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // Older isolated tests use only availability and ownership checks.
    PayzyPaymentService(PayzyProperties properties, OrderService orders, PaymentTransactionRepository payments) {
        this.properties = properties; this.orders = orders; this.payments = payments;
        placement = null; observations = null; orderRepository = null; carts = null;
        adapter = null; gateway = null; database = null;
    }

    public boolean isAvailable() { return properties.isConfiguredForInitiation(); }

    /** Availability is scoped to the authenticated account, never to a browser-stored role. */
    public boolean isAvailableFor(Authentication authentication) {
        return isAvailable() && isAuthenticatedAccount(authentication)
                && (!properties.isAdminOnly() || hasAdminAuthority(authentication));
    }

    public CheckoutStart checkoutCart(String key, CartOrderRequestDTO request, String email) {
        requireAvailable(email);
        AtomicBoolean created = new AtomicBoolean();
        Order order = placement.placeCartPayzy(key, request, email, placed -> {
            createAttempt(placed, request.getCity(), request.getState(), true); created.set(true);
        });
        return start(order.getId(), email, created.get());
    }

    public CheckoutStart checkoutDirect(String key, DirectOrderRequestDTO request, String email) {
        requireAvailable(email);
        AtomicBoolean created = new AtomicBoolean();
        Order order = placement.placeDirectPayzy(key, request, email, placed -> {
            createAttempt(placed, request.getCity(), request.getState(), false); created.set(true);
        });
        return start(order.getId(), email, created.get());
    }

    private void createAttempt(Order order, String city, String state, boolean cartCheckout) {
        PayzyAmounts amounts = PayzyAmounts.fromStoredOrder(order);
        String reference = "SK-" + UUID.randomUUID();
        var signed = adapter.prepare(order, amounts, reference, city, state, properties);
        PaymentTransaction p = new PaymentTransaction();
        p.setOrderId(order.getId()); p.setPaymentReference(reference);
        p.setExpectedAmount(amounts.customerTotal()); p.setXAmount(amounts.customerTotal()); p.setXFreight(amounts.xFreight());
        p.setShopId(properties.getShopId()); p.setTestMode(properties.getTestMode());
        p.setSignedFieldsJson(signed.json()); p.setSignedCanonical(signed.canonical());
        p.setRequestSignature(signed.signature()); p.setCartCheckout(cartCheckout);
        p.setCheckoutState("INITIATING"); p.setNextCheckAt(utcNow().plusMinutes(1));
        payments.saveAndFlush(p);
    }

    private CheckoutStart start(Long orderId, String email, boolean justCreated) {
        orders.getOrderById(orderId, email);
        PaymentTransaction p = payments.findByOrderId(orderId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Payzy attempt is unavailable"));
        if (!justCreated || !"INITIATING".equals(p.getCheckoutState()))
            return new CheckoutStart(orderId, p.getPaymentReference(), null, p.getPaymentStatus());
        try {
            String url = gateway.createCheckout(p.getSignedFieldsJson()).toASCIIString();
            database.executeWithoutResult(tx -> {
                PaymentTransaction locked = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if ("INITIATING".equals(locked.getCheckoutState())) {
                    locked.setCheckoutUrl(url); locked.setCheckoutState("READY"); payments.save(locked);
                }
            });
            return new CheckoutStart(orderId, p.getPaymentReference(), url, p.getPaymentStatus());
        } catch (PayzyGatewayClient.GatewayException failed) {
            log.warn("Payzy checkout initiation failed for order {}: {}", orderId, failed.getMessage());
            // A timeout may mean the provider accepted the request. Never POST the same reference again.
            database.executeWithoutResult(tx -> {
                Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow();
                PaymentTransaction locked = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                locked.setCheckoutState("UNCERTAIN"); locked.setPaymentStatus("REQUIRES_VERIFICATION");
                locked.setVerificationIssue("CHECKOUT_RESULT_UNKNOWN");
                order.setPaymentStatus("REQUIRES_VERIFICATION");
                payments.save(locked); orderRepository.save(order);
            });
            return new CheckoutStart(orderId, p.getPaymentReference(), null, "REQUIRES_VERIFICATION");
        }
    }
    public record CheckoutStart(Long orderId, String paymentReference, String checkoutUrl, String paymentStatus) {}

    /** Compatibility route: an order ID never causes a second provider POST. */
    public void initiate(Long orderId, String email) {
        requireAvailable(email); status(orderId, email);
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Use Payzy checkout with an Idempotency-Key");
    }

    public PaymentStatus status(Long orderId, String email) {
        if (orderId == null || orderId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid order ID required");
        Order order = orders.getOrderById(orderId, email); // owner check first
        if (!"PAYZY".equals(order.getPaymentMethod())) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payzy payment not found");
        PaymentTransaction p = payments.findByOrderId(orderId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Payzy payment not found"));
        return statusOf(p);
    }
    public PaymentStatus verifyCustomer(Long orderId, String email) {
        status(orderId, email); verifyOrder(orderId, false); return status(orderId, email);
    }
    public void verifyAdmin(Long orderId) {
        if (payments.findByOrderId(orderId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payzy payment not found");
        verifyOrder(orderId, true);
    }
    public void verifyReturn(Long orderId) { verifyOrder(orderId, false); }

    /** Rate limit and deduplicate before HTTPS; commit provider evidence in a fresh transaction. */
    public boolean verifyOrder(Long orderId, boolean admin) {
        String reference = database.execute(tx -> {
            PaymentTransaction p = payments.findByOrderIdForUpdate(orderId).orElse(null);
            if (p == null) return null;
            LocalDateTime now = utcNow();
            long cooldownSeconds = "PAID".equals(p.getPaymentStatus()) ? (admin ? 10 : 30) : 5;
            if (p.getLastCheckedAt() != null
                    && !p.getLastCheckedAt().isAfter(now.plusSeconds(60))
                    && p.getLastCheckedAt().isAfter(now.minusSeconds(cooldownSeconds))) return null;
            p.setLastCheckedAt(now); p.setCheckCount(p.getCheckCount() + 1);
            p.setNextCheckAt(nextCheck(now, p.getCheckCount(), p.getCreatedAt()));
            payments.save(p); return p.getPaymentReference();
        });
        if (reference == null) { cleanupCartIfPaid(orderId); return false; }
        PaymentTransaction snapshot = payments.findByOrderId(orderId).orElseThrow();
        try {
            var records = gateway.lookup(reference, snapshot.getTestMode());
            database.executeWithoutResult(tx -> applyStatus(orderId, records));
        } catch (PayzyGatewayClient.GatewayException failed) {
            log.warn("Payzy status verification failed for order {}: {}", orderId, failed.getMessage());
            database.executeWithoutResult(tx -> {
                PaymentTransaction p = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if (!"PAID".equals(p.getPaymentStatus())) {
                    p.setVerificationResult("LOOKUP_ERROR");
                    if (p.getVerificationIssue() == null) p.setVerificationIssue("STATUS_UNAVAILABLE");
                } else if (p.getVerificationIssue() == null) {
                    p.setVerificationIssue("STATUS_UNAVAILABLE_AFTER_PAID");
                }
                payments.save(p);
            });
        }
        cleanupCartIfPaid(orderId);
        return true;
    }

    /** Cart cleanup has its own durable marker so a cart failure cannot undo authenticated payment. */
    private void cleanupCartIfPaid(Long orderId) {
        PaymentTransaction pending = payments.findByOrderId(orderId).orElse(null);
        if (pending == null || !"PAID".equals(pending.getPaymentStatus())
                || !pending.isCartCheckout() || pending.getCartClearedAt() != null) return;
        try {
            database.executeWithoutResult(tx -> {
                Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow();
                PaymentTransaction p = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if (!"PAID".equals(p.getPaymentStatus()) || !p.isCartCheckout() || p.getCartClearedAt() != null) return;
                if (order.getUser() == null) throw new IllegalStateException("Payzy cart order has no account");
                Map<Long, Integer> quantities = new HashMap<>();
                for (OrderItem item : order.getOrderItems())
                    quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
                carts.removePurchasedQuantities(order.getUser().getEmail(), quantities);
                p.setCartClearedAt(utcNow());
                if ("CART_CLEANUP_FAILED".equals(p.getVerificationIssue())) p.setVerificationIssue(null);
                payments.save(p);
            });
        } catch (RuntimeException failed) {
            database.executeWithoutResult(tx -> {
                PaymentTransaction p = payments.findByOrderIdForUpdate(orderId).orElseThrow();
                if ("PAID".equals(p.getPaymentStatus()) && p.isCartCheckout() && p.getCartClearedAt() == null) {
                    if (p.getVerificationIssue() == null) p.setVerificationIssue("CART_CLEANUP_FAILED");
                    p.setNextCheckAt(utcNow().plusMinutes(5));
                    payments.save(p);
                }
            });
        }
    }

    private void applyStatus(Long orderId, List<PayzyGatewayClient.StatusRecord> records) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow();
        PaymentTransaction p = payments.findByOrderIdForUpdate(orderId).orElseThrow();
        if (!"PAYZY".equals(order.getPaymentMethod()) || !"LKR".equals(p.getCurrency())) {
            review(order, p, "LOCAL_PAYMENT_MISMATCH"); return;
        }
        try {
            PayzyAmounts stored = PayzyAmounts.fromStoredOrder(order);
            boolean validXAmount = stored.customerTotal().compareTo(p.getXAmount()) == 0
                    || stored.xAmount().compareTo(p.getXAmount()) == 0;
            if (stored.customerTotal().compareTo(p.getExpectedAmount()) != 0
                    || !validXAmount
                    || stored.xFreight().compareTo(p.getXFreight()) != 0) {
                review(order, p, "LOCAL_SNAPSHOT_MISMATCH"); return;
            }
        } catch (RuntimeException invalid) { review(order, p, "LOCAL_SNAPSHOT_MISMATCH"); return; }
        Map<String, java.math.BigDecimal> successfulReferences = new HashMap<>();
        String issue = null;
        PayzyGatewayClient.StatusRecord firstValid = null;
        for (var record : records) {
            if (!record.paid()) continue;
            var earlierAmount = successfulReferences.putIfAbsent(record.providerReference(), record.reportedAmount());
            if (earlierAmount != null) {
                if (earlierAmount.compareTo(record.reportedAmount()) != 0 && issue == null) issue = "PROVIDER_REFERENCE_CHANGED";
                continue;
            }
            PaymentObservation prior = observations.findByProviderReference(record.providerReference()).orElse(null);
            if (prior != null && !prior.getPayment().getId().equals(p.getId())) {
                issue = "CROSS_ORDER_PROVIDER_REFERENCE"; continue;
            }
            if (prior == null) {
                PaymentObservation observed = new PaymentObservation();
                observed.setPayment(p); observed.setProviderReference(record.providerReference());
                observed.setReportedAmount(record.reportedAmount());
                observed.setProviderCreatedAt(record.providerCreatedAt()); observations.save(observed);
            } else if (prior.getReportedAmount().compareTo(record.reportedAmount()) != 0 && issue == null)
                issue = "PROVIDER_REFERENCE_CHANGED";
            if (record.reportedAmount().compareTo(p.getExpectedAmount()) != 0 && issue == null) issue = "AMOUNT_MISMATCH";
            else if (firstValid == null) firstValid = record;
        }
        if (successfulReferences.isEmpty()) {
            if ("PAID".equals(p.getPaymentStatus())) {
                p.setVerificationIssue("PREVIOUSLY_PAID_STATUS_MISSING");
                payments.save(p); return;
            }
            p.setVerificationResult("NO_SUCCESS");
            if (p.getCreatedAt() != null && p.getCreatedAt().isBefore(utcNow().minusDays(7))
                    && !"PAID".equals(p.getPaymentStatus())) {
                review(order, p, "RECONCILIATION_WINDOW_ENDED"); return;
            }
            if (p.getVerificationIssue() == null) {
                p.setPaymentStatus("PENDING"); order.setPaymentStatus("PENDING");
            }
            payments.save(p); orderRepository.save(order); return;
        }
        if (!"CUSTOMER_TOTAL".equals(properties.getStatusAmountBasis())) issue = "AMOUNT_BASIS_UNCONFIRMED";
        if ("on".equals(p.getTestMode()) && issue == null) issue = "TEST_PAYMENT_NO_FULFILLMENT";
        // Sandbox orders intentionally hold no production stock; a live unreserved order remains unsafe.
        if ("CANCELLED".equals(order.getStatus()) || (!"on".equals(p.getTestMode())
                && !Boolean.TRUE.equals(order.getInventoryReserved())))
            issue = "LATE_PAYMENT_AFTER_CANCELLATION";
        if (issue != null || firstValid == null) {
            review(order, p, issue == null ? "PROVIDER_RECORD_REVIEW" : issue); return;
        }
        if (!"PAID".equals(p.getPaymentStatus())) {
            p.setPaymentStatus("PAID"); p.setVerifiedAt(utcNow());
            p.setVerificationSource("STATUS_API"); p.setVerificationResult("AUTHENTICATED_SUCCESS");
            p.setProviderTransactionId(firstValid.providerReference()); p.setReportedAmount(firstValid.reportedAmount());
            order.setPaymentStatus("PAID");
        }
        if (successfulReferences.size() > 1) p.setVerificationIssue("MULTIPLE_SUCCESSES");
        else if (!"MULTIPLE_SUCCESSES".equals(p.getVerificationIssue())) p.setVerificationIssue(null);
        LocalDateTime now = utcNow();
        p.setNextCheckAt(p.getCreatedAt() != null && p.getCreatedAt().isBefore(now.minusDays(7))
                ? null : now.plusHours(6));
        payments.save(p); orderRepository.save(order);
    }

    private void review(Order order, PaymentTransaction p, String issue) {
        p.setVerificationIssue(issue);
        if (!"PAID".equals(p.getPaymentStatus())) {
            p.setVerificationResult("REQUIRES_REVIEW");
            p.setPaymentStatus("REVIEW"); order.setPaymentStatus("REVIEW");
        }
        payments.save(p); orderRepository.save(order);
    }
    private static LocalDateTime utcNow() { return LocalDateTime.now(ZoneOffset.UTC); }

    private LocalDateTime nextCheck(LocalDateTime now, int count, LocalDateTime created) {
        if (created != null && created.isBefore(now.minusDays(7))) return null;
        return now.plusMinutes(Math.min(60, Math.max(1, 1L << Math.min(6, count))));
    }
    private PaymentStatus statusOf(PaymentTransaction p) {
        return new PaymentStatus(p.getOrderId(), p.getPaymentReference(), p.getExpectedAmount().toPlainString(),
                p.getCurrency(), p.getPaymentStatus(), p.getCreatedAt(), p.getVerifiedAt(), p.getCheckoutState(),
                p.getLastCheckedAt(), p.getVerificationSource(), p.getVerificationIssue());
    }
    public record PaymentStatus(Long orderId, String paymentReference, String expectedAmount, String currency,
            String paymentStatus, LocalDateTime createdAt, LocalDateTime verifiedAt, String checkoutState,
            LocalDateTime lastCheckedAt, String verificationSource, String verificationIssue) {}
    private void requireAvailable(String email) {
        if (!isAvailable()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payzy checkout is unavailable. Use cash on delivery.");
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticatedAccount(authentication))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        if (!authentication.getName().equals(email) || !isAvailableFor(authentication))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Payzy checkout is unavailable for this account");
    }

    private static boolean isAuthenticatedAccount(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean hasAdminAuthority(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(authority -> "ADMIN".equals(authority.getAuthority()));
    }
}

package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.dto.*;
import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.PayHerePayment;
import com.cosmetic.ecommerce.entity.PaymentTransaction;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.OrderRepository;
import com.cosmetic.ecommerce.repository.PayHerePaymentRepository;
import com.cosmetic.ecommerce.repository.ProductRepository;
import com.cosmetic.ecommerce.repository.PaymentTransactionRepository;
import com.cosmetic.ecommerce.repository.PaymentObservationRepository;
import com.cosmetic.ecommerce.repository.UserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@org.springframework.transaction.annotation.Transactional(readOnly = true)
public class AdminService {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final PaymentTransactionRepository paymentTransactions;
    private final PaymentObservationRepository paymentObservations;
    private final PayHerePaymentRepository payHerePayments;

    @Autowired
    public AdminService(OrderRepository orderRepository,
                        ProductRepository productRepository,
                        UserRepository userRepository, PaymentTransactionRepository paymentTransactions,
                        PaymentObservationRepository paymentObservations,
                        ObjectProvider<PayHerePaymentRepository> payHerePayments) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.paymentTransactions = paymentTransactions;
        this.paymentObservations = paymentObservations;
        this.payHerePayments = payHerePayments == null ? null : payHerePayments.getIfAvailable();
    }

    public AdminService(OrderRepository orderRepository,
                        ProductRepository productRepository,
                        UserRepository userRepository, PaymentTransactionRepository paymentTransactions,
                        PaymentObservationRepository paymentObservations) {
        this(orderRepository, productRepository, userRepository, paymentTransactions, paymentObservations, null);
    }

    // 1. Dashboard Summary ලබා ගැනීම
    public AdminDashboardDTO getDashboardSummary() {
        AdminDashboardDTO dashboard = new AdminDashboardDTO();

        List<Order> allOrders = orderRepository.findAll();

        // මුළු ආදායම ගණනය කිරීම (CANCELLED නොවන ඇණවුම් වල එකතුව)
        double totalRevenue = allOrders.stream()
                .filter(o -> o.getTotalAmount() != null && !"CANCELLED".equals(o.getStatus())
                        && "PAID".equals(o.getPaymentStatus())
                        && (("COD".equals(o.getPaymentMethod()) && o.getCodCollectedAt() != null)
                            || "PAYZY".equals(o.getPaymentMethod())
                            || ("BANK_TRANSFER".equals(o.getPaymentMethod()) && o.getBankTransferVerifiedAt() != null)
                            || ("PAYHERE".equals(o.getPaymentMethod()) && Boolean.TRUE.equals(o.getInventoryReserved()))))
                .mapToDouble(Order::getTotalAmount)
                .sum();

        dashboard.setTotalRevenue(totalRevenue);
        dashboard.setTotalOrders((long) allOrders.size());
        dashboard.setTotalProducts(productRepository.count());
        dashboard.setTotalUsers(userRepository.count());

        // තොග ප්‍රමාණය 10 හෝ ඊට අඩු භාණ්ඩ (Low-stock alerts)
        List<LowStockProductDTO> lowStock = productRepository.findByStockQuantityLessThanEqual(10)
                .stream()
                .map(p -> new LowStockProductDTO(
                        p.getId(),
                        p.getName(),
                        p.getBrand(),
                        p.getStockQuantity(),
                        p.getPrice()
                ))
                .collect(Collectors.toList());
        dashboard.setLowStockProducts(lowStock);

        // අලුත්ම ඇණවුම් 5 (Recent orders)
        List<RecentOrderDTO> recentOrders = orderRepository.findTop5ByOrderByOrderDateDesc()
                .stream()
                .map(o -> new RecentOrderDTO(
                        o.getId(),
                        o.getUser() != null ? o.getUser().getEmail() : "N/A",
                        o.getTotalAmount(),
                        o.getStatus(),
                        o.getOrderDate()
                ))
                .collect(Collectors.toList());
        dashboard.setRecentOrders(recentOrders);

        return dashboard;
    }

    // 2. සියලුම Users ලාගේ විස්තර ලබා ගැනීම
    public List<UserSummaryDTO> getAllUsers() {
        return userRepository.findAll().stream()
                .map(this::mapToUserDTO)
                .collect(Collectors.toList());
    }

    public List<AdminOrderDTO> getAllOrders() {
        var byOrder = paymentTransactions.findAll().stream().collect(java.util.stream.Collectors.toMap(PaymentTransaction::getOrderId, p -> p));
        var byPayment = paymentObservations.findAll().stream().collect(java.util.stream.Collectors.groupingBy(o -> o.getPayment().getId()));
        java.util.Map<Long, PayHerePayment> payHereByOrder = payHerePayments == null ? java.util.Map.of()
                : payHerePayments.findAll().stream().collect(java.util.stream.Collectors.toMap(PayHerePayment::getOrderId, p -> p));
        return orderRepository.findAll().stream().map(order -> {
            if ("PAYHERE".equals(order.getPaymentMethod())) {
                return AdminOrderDTO.fromPayHere(order, payHereByOrder.get(order.getId()));
            }
            PaymentTransaction payment = byOrder.get(order.getId());
            return AdminOrderDTO.from(order, payment, payment == null ? java.util.List.of()
                    : byPayment.getOrDefault(payment.getId(), java.util.List.of()));
        }).toList();
    }

    public AdminOrderDTO getOrder(Long id) {
        Order order = orderRepository.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Order not found"));
        if ("PAYHERE".equals(order.getPaymentMethod())) {
            return AdminOrderDTO.fromPayHere(order, payHerePayments == null ? null : payHerePayments.findByOrderId(id).orElse(null));
        }
        return AdminOrderDTO.from(order, paymentTransactions.findByOrderId(id).orElse(null),
                paymentTransactions.findByOrderId(id).map(p -> paymentObservations.findByPaymentIdOrderByObservedAtAsc(p.getId()))
                        .orElse(java.util.List.of()));
    }

    private UserSummaryDTO mapToUserDTO(User user) {
        UserSummaryDTO dto = new UserSummaryDTO();
        dto.setId(user.getId());
        dto.setName(user.getName()); // ඔබේ User entity එකේ username හෝ fullName නම් ඒ අනුව වෙනස් කරන්න
        dto.setEmail(user.getEmail());
        dto.setRole(java.util.Objects.toString(user.getRole(), "UNSUPPORTED")); // Role එක String එකක් නම් .toString() අවශ්‍ය නැත
        return dto;
    }
}

package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.dto.CartOrderRequestDTO.CartLine;
import com.cosmetic.ecommerce.dto.DirectOrderRequestDTO;
import com.cosmetic.ecommerce.entity.*;
import com.cosmetic.ecommerce.payzy.PayzyAmounts;
import com.cosmetic.ecommerce.payzy.PayzyCheckoutAdapter;
import com.cosmetic.ecommerce.payzy.PayzyProperties;
import com.cosmetic.ecommerce.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"})
@ContextConfiguration(classes = DeliveryFeeToggleTest.PersistenceConfiguration.class)
class DeliveryFeeToggleTest {
    @Configuration
    @EnableJpaRepositories(basePackageClasses = StoreSettingRepository.class)
    @EntityScan(basePackageClasses = StoreSetting.class)
    static class PersistenceConfiguration {}

    @Autowired StoreSettingRepository storeSettingsRepository;
    @Autowired OrderRepository orders;
    @Autowired ProductRepository products;
    @Autowired UserRepository users;
    @Autowired PromotionRepository promotionRepository;
    @Autowired EntityManager entityManager;

    private static ObjectProvider<StoreSettingsService> providerOf(StoreSettingsService service) {
        @SuppressWarnings("unchecked")
        ObjectProvider<StoreSettingsService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(service);
        return provider;
    }

    @Test void pricingAndPayzySupportZeroDeliveryChargeWhenDisabled() {
        Product product = new Product();
        product.setId(1L);
        product.setName("Serum");
        product.setPrice(new BigDecimal("2500.00"));
        product.setStockQuantity(20);

        OrderPricing.Totals enabled = OrderPricing.calculate(List.of(new OrderPricing.Line(product, 1)), null, true);
        assertEquals(new BigDecimal("400.00"), enabled.deliveryCharge());
        assertEquals(new BigDecimal("2900.00"), enabled.total());

        OrderPricing.Totals disabled = OrderPricing.calculate(List.of(new OrderPricing.Line(product, 1)), null, false);
        assertEquals(new BigDecimal("0.00"), disabled.deliveryCharge());
        assertEquals(new BigDecimal("2500.00"), disabled.total());

        PayzyAmounts freeAmounts = PayzyAmounts.fromPricing(disabled);
        assertEquals(new BigDecimal("2500.00"), freeAmounts.xAmount());
        assertEquals(new BigDecimal("0.00"), freeAmounts.xFreight());
        assertEquals(new BigDecimal("2500.00"), freeAmounts.customerTotal());
        assertEquals("0.00", freeAmounts.xFreightWire());
        assertEquals("2500.00", freeAmounts.customerTotalWire());

        // Invalid freight values must still be rejected.
        assertThrows(IllegalArgumentException.class,
                () -> new PayzyAmounts(new BigDecimal("2500.00"), new BigDecimal("200.00"), new BigDecimal("2700.00")));
        assertThrows(IllegalArgumentException.class,
                () -> new PayzyAmounts(new BigDecimal("2500.00"), new BigDecimal("800.00"), new BigDecimal("3300.00")));

        PayzyProperties props = mock(PayzyProperties.class);
        when(props.getShopId()).thenReturn("1838");
        when(props.getShopSecret()).thenReturn("synthetic-secret");
        when(props.getResponseUrl()).thenReturn("https://api.sekkin.lk/api/payments/payzy/return");
        when(props.getTestMode()).thenReturn("on");

        Order order = new Order();
        order.setCustomerName("Jane Doe");
        order.setShippingAddress("123 Galle Road");
        order.setPostalCode("10100");
        order.setCustomerPhone("0771234567");
        order.setCustomerEmail("jane@example.test");

        PayzyCheckoutAdapter adapter = new PayzyCheckoutAdapter(new ObjectMapper());
        var signed = adapter.prepare(order, freeAmounts, "SK-test-free", "Colombo", "Western", props);
        assertEquals("2500.00", signed.fields().get("x_amount"));
        assertEquals("0.00", signed.fields().get("x_freight"));

        // Zero customer total (e.g., 100% promo + free delivery) must be rejected for Payzy.
        OrderPricing.Totals zeroOrder = OrderPricing.calculate(
                List.of(new OrderPricing.Line(product, 1)),
                new OrderPricing.PromotionRule("FREE100", new BigDecimal("100"), Set.of(1L)),
                false);
        assertEquals(new BigDecimal("0.00"), zeroOrder.total());
        ResponseStatusException zeroError = assertThrows(ResponseStatusException.class,
                () -> adapter.prepare(order, PayzyAmounts.fromPricing(zeroOrder), "SK-test-zero", "Colombo", "Western", props));
        assertEquals(HttpStatus.BAD_REQUEST, zeroError.getStatusCode());
    }

    @Test void togglingDeliveryFeeUpdatesQuotesAndNewOrdersWithoutMutatingHistory() {
        StoreSettingsService settings = new StoreSettingsService(storeSettingsRepository);
        assertTrue(settings.isDeliveryFeeEnabled());
        assertEquals(new BigDecimal("400.00"), settings.currentDeliveryCharge());

        Product product = new Product();
        product.setName("Moisturizer");
        product.setPrice(new BigDecimal("2500.00"));
        product.setStockQuantity(20);
        product = products.saveAndFlush(product);

        User savedUser = new User();
        savedUser.setName("Customer One");
        savedUser.setEmail("toggle-customer@example.test");
        savedUser.setPassword("synthetic-test-only");
        savedUser.setRole("USER");
        final User user = users.saveAndFlush(savedUser);

        CartService carts = mock(CartService.class);
        PromotionService promotions = new PromotionService(promotionRepository, products);
        CheckoutQuoteService quoteService = new CheckoutQuoteService(products, promotions, providerOf(settings));
        OrderService orderService = new OrderService(orders, carts, products, users, promotions, providerOf(settings));

        // 1. Default ON -> quote and order charge Rs. 400.00
        var quoteOn = quoteService.quote(List.of(new CartLine(product.getId(), 1)), null);
        assertEquals(new BigDecimal("400.00"), quoteOn.deliveryCharge());
        assertEquals(new BigDecimal("2900.00"), quoteOn.total());

        DirectOrderRequestDTO reqOn = directRequest(product.getId(), "COD", new BigDecimal("2900.00"));
        Order orderWhileOn = orderService.createDirectOrder(reqOn, user.getEmail());
        assertEquals(400.0, orderWhileOn.getDeliveryCharge());
        assertEquals(2900.0, orderWhileOn.getTotalAmount());

        // 2. Toggle OFF -> quote and new orders (COD + Payzy) charge Rs. 0.00
        var updated = settings.setDeliveryFeeEnabled(false, "admin@sekkin.lk");
        assertFalse(updated.enabled());
        assertEquals(new BigDecimal("0.00"), updated.deliveryCharge());
        assertEquals("admin@sekkin.lk", updated.updatedBy());
        assertNotNull(updated.updatedAt());

        var quoteOff = quoteService.quote(List.of(new CartLine(product.getId(), 1)), null);
        assertEquals(new BigDecimal("0.00"), quoteOff.deliveryCharge());
        assertEquals(new BigDecimal("2500.00"), quoteOff.total());

        // Stale expectedTotal (Rs. 2900) must be rejected with 409 Conflict.
        DirectOrderRequestDTO staleReq = directRequest(product.getId(), "COD", new BigDecimal("2900.00"));
        ResponseStatusException staleError = assertThrows(ResponseStatusException.class,
                () -> orderService.createDirectOrder(staleReq, user.getEmail()));
        assertEquals(HttpStatus.CONFLICT, staleError.getStatusCode());

        // Direct COD while OFF
        DirectOrderRequestDTO reqOff = directRequest(product.getId(), "COD", new BigDecimal("2500.00"));
        Order directWhileOff = orderService.createDirectOrder(reqOff, user.getEmail());
        assertEquals(0.0, directWhileOff.getDeliveryCharge());
        assertEquals(2500.0, directWhileOff.getTotalAmount());

        // Cart COD + Payzy Cart while OFF
        Cart cart = new Cart();
        cart.setUser(user);
        CartItem cartItem = new CartItem();
        cartItem.setProduct(product);
        cartItem.setQuantity(1);
        cart.getItems().add(cartItem);
        when(carts.getCart(user.getEmail())).thenReturn(cart);

        Order cartWhileOff = orderService.createOrder(user.getEmail(), "Test address", null, new BigDecimal("2500.00"), null, null);
        assertEquals(0.0, cartWhileOff.getDeliveryCharge());
        assertEquals(2500.0, cartWhileOff.getTotalAmount());

        Order payzyCartOff = orderService.createPayzyCartOrder(user.getEmail(), "Test address", null, new BigDecimal("2500.00"),
                null, null, List.of(new CartLine(product.getId(), 1)), "0771234567", "Customer One", user.getEmail(), "10100", true);
        assertEquals(0.0, payzyCartOff.getDeliveryCharge());
        assertEquals(2500.0, payzyCartOff.getTotalAmount());
        assertEquals(new BigDecimal("0.00"), PayzyAmounts.fromStoredOrder(payzyCartOff).xFreight());
        assertEquals(new BigDecimal("2500.00"), PayzyAmounts.fromStoredOrder(payzyCartOff).customerTotal());

        // 3. Toggle back ON -> new order charges Rs. 400.00 while earlier orders remain untouched.
        settings.setDeliveryFeeEnabled(true, "admin@sekkin.lk");
        DirectOrderRequestDTO reqBackOn = directRequest(product.getId(), "COD", new BigDecimal("2900.00"));
        Order orderBackOn = orderService.createDirectOrder(reqBackOn, user.getEmail());
        orders.flush();
        entityManager.clear();

        assertEquals(400.0, orders.findById(orderWhileOn.getId()).orElseThrow().getDeliveryCharge());
        assertEquals(0.0, orders.findById(directWhileOff.getId()).orElseThrow().getDeliveryCharge());
        assertEquals(0.0, orders.findById(cartWhileOff.getId()).orElseThrow().getDeliveryCharge());
        assertEquals(400.0, orders.findById(orderBackOn.getId()).orElseThrow().getDeliveryCharge());
    }

    private static DirectOrderRequestDTO directRequest(Long productId, String method, BigDecimal expectedTotal) {
        DirectOrderRequestDTO dto = new DirectOrderRequestDTO();
        dto.setProductId(productId);
        dto.setQuantity(1);
        dto.setName("Customer One");
        dto.setPhoneNumber("0771234567");
        dto.setAddress("123 Galle Road");
        dto.setEmail("toggle-customer@example.test");
        dto.setPaymentMethod(method);
        dto.setExpectedTotal(expectedTotal);
        return dto;
    }
}

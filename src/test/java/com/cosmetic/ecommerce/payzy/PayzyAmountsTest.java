package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.entity.Product;
import com.cosmetic.ecommerce.service.OrderPricing;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PayzyAmountsTest {
    private Product product(long id, String price) {
        Product product = new Product();
        product.setId(id); product.setPrice(new BigDecimal(price));
        return product;
    }

    private Order storedOrder(double unitPrice, int quantity, double coupon, double freight, double total) {
        Order order = new Order();
        OrderItem item = new OrderItem();
        item.setOrder(order); item.setPrice(unitPrice); item.setQuantity(quantity);
        order.getOrderItems().add(item);
        order.setCouponDiscount(coupon); order.setDeliveryCharge(freight); order.setTotalAmount(total);
        return order;
    }

    @Test void confirmedFourteenThousandExampleUsesMerchandiseAndFreightSeparately() {
        var pricing = OrderPricing.calculate(List.of(new OrderPricing.Line(product(1, "13600.00"), 1)), null);
        PayzyAmounts amounts = PayzyAmounts.fromPricing(pricing);
        assertEquals(new BigDecimal("13600.00"), amounts.xAmount());
        assertEquals("13600.00", amounts.xAmountWire());
        assertEquals(new BigDecimal("400.00"), amounts.xFreight());
        assertEquals("400.00", amounts.xFreightWire());
        assertEquals(new BigDecimal("14000.00"), amounts.customerTotal());

        PayzyAmounts stored = PayzyAmounts.fromStoredOrder(storedOrder(6800.0, 2, 0, 400, 14000));
        assertEquals(amounts, stored);
    }

    @Test void eligibleCouponReducesMerchandiseOnly() {
        var pricing = OrderPricing.calculate(List.of(
                new OrderPricing.Line(product(1, "6000.00"), 1),
                new OrderPricing.Line(product(2, "7600.00"), 1)),
                new OrderPricing.PromotionRule("SKIN10", new BigDecimal("10"), Set.of(1L)));
        PayzyAmounts amounts = PayzyAmounts.fromPricing(pricing);
        assertEquals(new BigDecimal("600.00"), pricing.couponDiscount());
        assertEquals(new BigDecimal("13000.00"), amounts.xAmount());
        assertEquals(new BigDecimal("400.00"), amounts.xFreight());
        assertEquals(new BigDecimal("13400.00"), amounts.customerTotal());
        assertEquals(amounts, PayzyAmounts.fromStoredOrder(storedOrder(13600, 1, 600, 400, 13400)));
    }

    @Test void roundedCouponDiscountIsRemovedBeforeFreight() {
        var pricing = OrderPricing.calculate(List.of(new OrderPricing.Line(product(1, "0.05"), 1)),
                new OrderPricing.PromotionRule("SKIN10", new BigDecimal("10"), Set.of(1L)));
        PayzyAmounts amounts = PayzyAmounts.fromPricing(pricing);
        assertEquals(new BigDecimal("0.01"), pricing.couponDiscount());
        assertEquals(new BigDecimal("0.04"), amounts.xAmount());
        assertEquals(new BigDecimal("400.04"), amounts.customerTotal());
    }

    @Test void duplicateFreightAndInconsistentStoredAmountsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new PayzyAmounts(new BigDecimal("13600.00"), new BigDecimal("400.00"), new BigDecimal("14400.00")));
        assertThrows(IllegalArgumentException.class,
                () -> PayzyAmounts.fromStoredOrder(storedOrder(13600, 1, 0, 800, 14400)));
        assertThrows(IllegalArgumentException.class,
                () -> PayzyAmounts.fromStoredOrder(storedOrder(13600, 1, 0, 400, 14400)));
        assertThrows(IllegalArgumentException.class,
                () -> PayzyAmounts.fromStoredOrder(storedOrder(13600, 1, 14000, 400, 400)));
    }
}

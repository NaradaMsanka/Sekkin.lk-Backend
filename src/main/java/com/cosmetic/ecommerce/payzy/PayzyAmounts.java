package com.cosmetic.ecommerce.payzy;

import com.cosmetic.ecommerce.entity.Order;
import com.cosmetic.ecommerce.entity.OrderItem;
import com.cosmetic.ecommerce.service.OrderPricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Merchant-confirmed amount split. This does not authorize a Payzy request or payment. */
public record PayzyAmounts(BigDecimal xAmount, BigDecimal xFreight, BigDecimal customerTotal) {
    public PayzyAmounts {
        xAmount = exactCents(xAmount, "Merchandise amount");
        xFreight = exactCents(xFreight, "Freight amount");
        customerTotal = exactCents(customerTotal, "Customer total");
        boolean validFreight = xFreight.compareTo(OrderPricing.DELIVERY_CHARGE) == 0
                || xFreight.compareTo(OrderPricing.ZERO_DELIVERY_CHARGE) == 0;
        if (xAmount.signum() < 0 || !validFreight
                || xAmount.add(xFreight).compareTo(customerTotal) != 0)
            throw new IllegalArgumentException("Payzy amount, freight and order total do not match");
    }

    public static PayzyAmounts fromPricing(OrderPricing.Totals totals) {
        if (totals == null) throw new IllegalArgumentException("Order pricing is required");
        return new PayzyAmounts(totals.merchandisePayable(), totals.deliveryCharge(), totals.total());
    }

    /** Rebuilds the split from immutable order-line prices and stored coupon/delivery amounts. */
    public static PayzyAmounts fromStoredOrder(Order order) {
        if (order == null || order.getOrderItems() == null || order.getOrderItems().isEmpty())
            throw new IllegalArgumentException("Stored order lines are required");
        BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
        for (OrderItem item : order.getOrderItems()) {
            if (item == null || item.getQuantity() == null || item.getQuantity() <= 0)
                throw new IllegalArgumentException("Stored order quantity is invalid");
            BigDecimal price = money(item.getPrice(), "Stored unit price");
            if (price.signum() <= 0) throw new IllegalArgumentException("Stored unit price is invalid");
            subtotal = subtotal.add(price.multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        BigDecimal coupon = order.getCouponDiscount() == null ? BigDecimal.ZERO.setScale(2)
                : money(order.getCouponDiscount(), "Stored coupon discount");
        if (coupon.signum() < 0 || coupon.compareTo(subtotal) > 0)
            throw new IllegalArgumentException("Stored coupon discount is invalid");
        return new PayzyAmounts(subtotal.subtract(coupon), money(order.getDeliveryCharge(), "Stored delivery charge"),
                money(order.getTotalAmount(), "Stored order total"));
    }

    public String xAmountWire() { return xAmount.toPlainString(); }
    public String xFreightWire() { return xFreight.toPlainString(); }
    public String customerTotalWire() { return customerTotal.toPlainString(); }

    private static BigDecimal money(Double value, String field) {
        if (value == null || !Double.isFinite(value)) throw new IllegalArgumentException(field + " is invalid");
        return exactCents(BigDecimal.valueOf(value), field);
    }

    private static BigDecimal exactCents(BigDecimal value, String field) {
        if (value == null) throw new IllegalArgumentException(field + " is invalid");
        try { return value.setScale(2, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException invalid) { throw new IllegalArgumentException(field + " must have at most two decimal places", invalid); }
    }
}

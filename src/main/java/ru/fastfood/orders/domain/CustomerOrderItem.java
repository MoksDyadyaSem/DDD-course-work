package ru.fastfood.orders.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class CustomerOrderItem {

	private Long id;
	private final long dishId;
	private final String dishName;
	private final BigDecimal unitPrice;
	private int quantity;
	private boolean prepared;

	public CustomerOrderItem(Long id, long dishId, String dishName, BigDecimal unitPrice, int quantity, boolean prepared) {
		this.id = id;
		this.dishId = dishId;
		this.dishName = dishName;
		this.unitPrice = money(unitPrice);
		this.quantity = quantity;
		this.prepared = prepared;
	}

	public static CustomerOrderItem snapshot(MenuDish dish, int quantity) {
		return new CustomerOrderItem(null, dish.id(), dish.name(), dish.price(), quantity, false);
	}

	public Long getId() {
		return id;
	}

	public void assignId(long id) {
		this.id = id;
	}

	public long getDishId() {
		return dishId;
	}

	public String getDishName() {
		return dishName;
	}

	public BigDecimal getUnitPrice() {
		return unitPrice;
	}

	public int getQuantity() {
		return quantity;
	}

	public boolean isPrepared() {
		return prepared;
	}

	public BigDecimal lineAmount() {
		return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.UNNECESSARY);
	}

	void increaseQuantity(int extra) {
		this.quantity += extra;
	}

	void changeQuantity(int quantity) {
		this.quantity = quantity;
	}

	void markPrepared() {
		this.prepared = true;
	}

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.UNNECESSARY);
	}

}

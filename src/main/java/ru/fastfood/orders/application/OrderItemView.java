package ru.fastfood.orders.application;

import java.math.BigDecimal;

public record OrderItemView(
		long id,
		long dishId,
		String dishName,
		BigDecimal unitPrice,
		int quantity,
		BigDecimal lineAmount,
		boolean prepared) {
}

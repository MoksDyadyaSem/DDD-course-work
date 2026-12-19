package ru.fastfood.orders.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record OrderView(
		long id,
		String status,
		BigDecimal totalAmount,
		OffsetDateTime createdAt,
		OffsetDateTime placedAt,
		OffsetDateTime cookingStartedAt,
		OffsetDateTime readyAt,
		OffsetDateTime completedAt,
		OffsetDateTime cancelledAt,
		List<OrderItemView> items) {
}

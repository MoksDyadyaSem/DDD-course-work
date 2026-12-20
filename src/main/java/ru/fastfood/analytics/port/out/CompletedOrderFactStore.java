package ru.fastfood.analytics.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public interface CompletedOrderFactStore {

	boolean available();

	void insert(Fact fact);

	boolean exists(long orderId);

	CompletedOrdersStats query(LocalDate from, LocalDate to);

	record Fact(long orderId, OffsetDateTime completedAt, LocalDate restaurantDate, BigDecimal totalAmount,
			OffsetDateTime ingestedAt) {
	}

	record CompletedOrdersStats(long completedOrderCount, BigDecimal completedOrdersAmount) {
	}

}

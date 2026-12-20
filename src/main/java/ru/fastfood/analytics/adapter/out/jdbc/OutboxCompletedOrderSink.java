package ru.fastfood.analytics.adapter.out.jdbc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.springframework.stereotype.Component;

import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;
import ru.fastfood.shared.port.CompletedOrderSink;
import ru.fastfood.shared.port.RestaurantClock;

/**
 * Writes the analytics outbox row in the caller's PostgreSQL transaction.
 * ClickHouse is not contacted here.
 */
@Component
public class OutboxCompletedOrderSink implements CompletedOrderSink {

	private final AnalyticsOutboxStore outbox;
	private final RestaurantClock clock;

	public OutboxCompletedOrderSink(AnalyticsOutboxStore outbox, RestaurantClock clock) {
		this.outbox = outbox;
		this.clock = clock;
	}

	@Override
	public void publish(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount) {
		LocalDate restaurantDate = completedAt.atZoneSameInstant(clock.zone()).toLocalDate();
		outbox.insertNewIfAbsent(orderId, completedAt, restaurantDate, totalAmount, clock.now());
	}

}
